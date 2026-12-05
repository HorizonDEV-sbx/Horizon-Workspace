/*
 * Collegamento con il PC (agente di Horizon Workspace) e con il server di Horizon Account.
 *
 * Ogni richiesta al PC è firmata: HMAC-SHA256(chiave, "METODO\npercorso\nora\nnonce\nsha256(corpo)").
 * Prima si prova in rete locale (indirizzi del PC); se il PC non risponde e c'è Horizon Account, la
 * stessa richiesta firmata passa dal server, che la consegna al PC (anche fuori casa).
 */
import Foundation
import CryptoKit

enum HZError: LocalizedError {
    case api(status: Int, code: String, message: String)
    case unreachable
    case notPaired
    case badResponse
    case denied
    case pcProof
    case timeout

    var errorDescription: String? {
        switch self {
        case .api(_, _, let m): return m.prefix(1).uppercased() + m.dropFirst()
        case .unreachable: return "Il PC non risponde. È acceso e nella stessa rete?"
        case .notPaired: return "Questo PC non è abbinato"
        case .badResponse: return "Risposta non valida dal PC"
        case .denied: return "Il PC ha rifiutato l'abbinamento"
        case .pcProof: return "Il PC non conosce il codice: abbinamento interrotto"
        case .timeout: return "Nessuna risposta: approva l'abbinamento sul PC entro 3 minuti"
        }
    }

    var code: String? { if case .api(_, let c, _) = self { return c } else { return nil } }
}

private extension Data {
    var hex: String { map { String(format: "%02x", $0) }.joined() }
}

enum HZCrypto {
    static func sign(key: Data, method: String, path: String, ts: String, nonce: String, body: Data) -> String {
        let s = "\(method.uppercased())\n\(path)\n\(ts)\n\(nonce)\n\(Data(SHA256.hash(data: body)).hex)"
        let mac = HMAC<SHA256>.authenticationCode(for: Data(s.utf8), using: SymmetricKey(data: key))
        return Data(mac).base64EncodedString()
    }

    static func mac(_ key: Data, _ msg: Data) -> Data {
        Data(HMAC<SHA256>.authenticationCode(for: msg, using: SymmetricKey(data: key)))
    }

    static func headers(auth: PCAuth, method: String, path: String, body: Data) -> [String: String] {
        let ts = String(Int(Date().timeIntervalSince1970))
        var b = [UInt8](repeating: 0, count: 12)
        _ = SecRandomCopyBytes(kSecRandomDefault, b.count, &b)
        let nonce = Data(b).hex
        return ["X-HW-Device": auth.headerDevice, "X-HW-Time": ts, "X-HW-Nonce": nonce,
                "X-HW-Sig": sign(key: auth.keyData, method: method, path: path, ts: ts, nonce: nonce, body: body)]
    }
}

private struct APIErrorBody: Decodable { var error: String?; var message: String? }

private func apiError(_ status: Int, _ data: Data) -> HZError {
    let b = try? JSONDecoder().decode(APIErrorBody.self, from: data)
    return .api(status: status, code: b?.error ?? "http_\(status)", message: b?.message ?? b?.error ?? "Errore \(status)")
}

enum PCClient {
    static let lan: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 3
        c.timeoutIntervalForResource = 6
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    static let net: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.timeoutIntervalForRequest = 30
        c.waitsForConnectivity = false
        return URLSession(configuration: c)
    }()

    /// Richiesta firmata al PC. Restituisce il corpo della risposta e l'indirizzo che ha risposto (nil = tramite server).
    static func send(_ pc: PCRecord, _ method: String, _ path: String, json: [String: Any]? = nil,
                     account: AccountSession?) async throws -> (Data, String?) {
        guard let auth = pc.auth ?? pc.account else { throw HZError.notPaired }
        let body = try json.map { try JSONSerialization.data(withJSONObject: $0) } ?? Data()
        let headers = HZCrypto.headers(auth: auth, method: method, path: path, body: body)
        var lastError: Error = HZError.unreachable
        for host in pc.addresses.prefix(4) {
            guard let url = URL(string: "http://\(hostPart(host)):\(pc.port)\(path)") else { continue }
            var req = URLRequest(url: url)
            req.httpMethod = method
            headers.forEach { req.setValue($1, forHTTPHeaderField: $0) }
            if !body.isEmpty {
                req.httpBody = body
                req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            }
            do {
                let (data, resp) = try await lan.data(for: req)
                let st = (resp as? HTTPURLResponse)?.statusCode ?? 0
                guard st == 200 else { throw apiError(st, data) }
                return (data, host)
            } catch let e as HZError {
                throw e          // il PC ha risposto con un errore: inutile riprovare altrove
            } catch {
                lastError = error
            }
        }
        // fuori casa: tramite Horizon Account
        if case .account(let accountPC, _, _)? = pc.account, let s = account {
            return (try await Account.relay(s, pcId: accountPC, method: method, path: path, headers: headers, body: body), nil)
        }
        if (lastError as? URLError) != nil { throw HZError.unreachable }
        throw lastError
    }

    static func hostPart(_ h: String) -> String { h.contains(":") ? "[\(h)]" : h }

    // ---------- richieste comode ----------

    static func catalog(_ pc: PCRecord, account: AccountSession?) async throws -> (Catalog, String?) {
        let (d, host) = try await send(pc, "GET", "/v1/catalog", account: account)
        guard let c = try? JSONDecoder().decode(Catalog.self, from: d) else { throw HZError.badResponse }
        return (c, host)
    }

    static func status(_ pc: PCRecord, account: AccountSession?) async throws -> PCStatus {
        let (d, _) = try await send(pc, "GET", "/v1/status", account: account)
        guard let s = try? JSONDecoder().decode(PCStatus.self, from: d) else { throw HZError.badResponse }
        return s
    }

    static func run(_ pc: PCRecord, action: String, account: AccountSession?) async throws -> String {
        let (d, _) = try await send(pc, "POST", "/v1/run", json: ["action": action], account: account)
        let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any]
        return o?["message"] as? String ?? "Fatto"
    }

    static func setActive(_ pc: PCRecord, profile: String, account: AccountSession?) async throws {
        _ = try await send(pc, "POST", "/v1/profile", json: ["id": profile], account: account)
    }

    static func saveProfiles(_ pc: PCRecord, _ profiles: [Profile], active: String?, account: AccountSession?) async throws -> Catalog {
        let p = try JSONSerialization.jsonObject(with: JSONEncoder().encode(profiles))
        var body: [String: Any] = ["profiles": p]
        if let a = active { body["active_profile"] = a }
        let (d, _) = try await send(pc, "PUT", "/v1/profiles", json: body, account: account)
        guard let c = try? JSONDecoder().decode(Catalog.self, from: d) else { throw HZError.badResponse }
        return c
    }

    // ---------- abbinamento con il codice ----------

    struct Info: Decodable { var app: String; var id: String; var name: String; var port: Int; var version: String? }

    static func info(host: String, port: Int) async throws -> Info {
        guard let url = URL(string: "http://\(hostPart(host)):\(port)/v1/info") else { throw HZError.unreachable }
        do {
            let (d, _) = try await lan.data(from: url)
            guard let i = try? JSONDecoder().decode(Info.self, from: d), i.app == "horizon-workspace" else { throw HZError.badResponse }
            return i
        } catch let e as HZError { throw e } catch { throw HZError.unreachable }
    }

    private struct PairResponse: Decodable { var request: String; var pub: String; var proof: String; var pc: PCInfo }
    private struct PairStatus: Decodable { var status: String; var device: String? }

    /// Abbinamento: X25519 + prova HMAC con il codice, poi attesa dell'approvazione sul PC.
    static func pair(host: String, port: Int, code: String, deviceName: String, kind: String,
                     waiting: @escaping @MainActor () -> Void) async throws -> PCRecord {
        let codeData = Data(code.utf8)
        let priv = Curve25519.KeyAgreement.PrivateKey()
        let pub = priv.publicKey.rawRepresentation
        let proof = HZCrypto.mac(codeData, Data("hzw-pair-1".utf8) + pub)
        let base = "http://\(hostPart(host)):\(port)"
        var req = URLRequest(url: URL(string: base + "/v1/pair")!)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.httpBody = try JSONSerialization.data(withJSONObject: [
            "name": deviceName, "kind": kind, "pub": pub.base64EncodedString(), "proof": proof.base64EncodedString()])
        let data: Data, resp: URLResponse
        do { (data, resp) = try await lan.data(for: req) } catch { throw HZError.unreachable }
        let st = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard st == 200 else { throw apiError(st, data) }
        guard let r = try? JSONDecoder().decode(PairResponse.self, from: data),
              let pcPub = Data(base64Encoded: r.pub), let pcProof = Data(base64Encoded: r.proof) else { throw HZError.badResponse }
        guard HZCrypto.mac(codeData, Data("hzw-pair-pc-1".utf8) + pcPub + pub) == pcProof else { throw HZError.pcProof }
        let shared = try priv.sharedSecretFromKeyAgreement(with: Curve25519.KeyAgreement.PublicKey(rawRepresentation: pcPub))
        let key = shared.hkdfDerivedSymmetricKey(using: SHA256.self, salt: codeData,
                                                 sharedInfo: Data("hzw-key-1".utf8) + pub + pcPub, outputByteCount: 32)
        let keyData = key.withUnsafeBytes { Data($0) }
        await waiting()
        let deadline = Date().addingTimeInterval(180)
        while Date() < deadline {
            try await Task.sleep(nanoseconds: 1_200_000_000)
            guard let (d, _) = try? await lan.data(from: URL(string: base + "/v1/pair/" + r.request)!),
                  let s = try? JSONDecoder().decode(PairStatus.self, from: d) else { continue }
            if s.status == "denied" { throw HZError.denied }
            if s.status == "approved", let dev = s.device {
                var pc = PCRecord(id: r.pc.id, name: r.pc.name, addresses: [host], port: port,
                                  auth: .code(deviceId: dev, key: keyData.base64EncodedString()))
                if let (c, _) = try? await catalog(pc, account: nil) { pc.catalog = c; pc.updated = Date() }
                return pc
            }
        }
        throw HZError.timeout
    }
}

// MARK: - Horizon Account

enum Account {
    struct LoginResponse: Decodable { var token: String; var device_id: String }
    struct Lan: Decodable { var addresses: [String]?; var port: Int? }
    struct AccountPC: Decodable {
        var id: String
        var name: String
        var online: Bool
        var catalog: Catalog?
        var lan: Lan?
        var lan_key: String?
        var device_id: String?

        enum CodingKeys: String, CodingKey { case id, name, online, catalog, lan, lan_key, device_id }
        init(from d: Decoder) throws {
            let c = try d.container(keyedBy: CodingKeys.self)
            id = try c.decode(String.self, forKey: .id)
            name = try c.decode(String.self, forKey: .name)
            online = (try? c.decode(Bool.self, forKey: .online)) ?? false
            catalog = try? c.decode(Catalog.self, forKey: .catalog)   // {} per un PC appena registrato
            lan = try? c.decode(Lan.self, forKey: .lan)
            lan_key = try? c.decode(String.self, forKey: .lan_key)
            device_id = try? c.decode(String.self, forKey: .device_id)
        }
    }
    private struct PCList: Decodable { var pcs: [AccountPC] }
    private struct Submit: Decodable { var command_id: String }
    private struct RelayResult: Decodable { var status: String }

    static func call(_ server: String, _ method: String, _ path: String, token: String? = nil,
                     json: [String: Any]? = nil) async throws -> Data {
        guard let url = URL(string: server.trimmingCharacters(in: CharacterSet(charactersIn: "/ ")) + path) else {
            throw HZError.api(status: 0, code: "bad_server", message: "indirizzo del server non valido")
        }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        if let t = token { req.setValue("Bearer " + t, forHTTPHeaderField: "Authorization") }
        if let j = json { req.httpBody = try JSONSerialization.data(withJSONObject: j) }
        let data: Data, resp: URLResponse
        do { (data, resp) = try await PCClient.net.data(for: req) } catch {
            throw HZError.api(status: 0, code: "server_unreachable", message: "server di Horizon Account non raggiungibile")
        }
        let st = (resp as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(st) else { throw apiError(st, data) }
        return data
    }

    static func login(server: String, email: String, password: String, register: Bool,
                      deviceName: String, kind: String) async throws -> AccountSession {
        if register {
            _ = try await call(server, "POST", "/v1/auth/register", json: ["email": email, "password": password])
        }
        let d = try await call(server, "POST", "/v1/auth/login", json: [
            "email": email, "password": password, "device": ["name": deviceName, "kind": kind]])
        guard let r = try? JSONDecoder().decode(LoginResponse.self, from: d) else { throw HZError.badResponse }
        return AccountSession(server: server, email: email.lowercased(), token: r.token, deviceId: r.device_id)
    }

    static func logout(_ s: AccountSession) async {
        _ = try? await call(s.server, "POST", "/v1/auth/logout", token: s.token, json: [:])
    }

    static func pcs(_ s: AccountSession) async throws -> [AccountPC] {
        let d = try await call(s.server, "GET", "/v1/pcs", token: s.token)
        guard let l = try? JSONDecoder().decode(PCList.self, from: d) else { throw HZError.badResponse }
        return l.pcs
    }

    /// Inoltra una richiesta già firmata al PC tramite il server e ne aspetta la risposta.
    static func relay(_ s: AccountSession, pcId: String, method: String, path: String,
                      headers: [String: String], body: Data) async throws -> Data {
        let sd = try await call(s.server, "POST", "/v1/pcs/\(pcId)/commands", token: s.token, json: [
            "request": ["method": method, "path": path, "headers": headers, "body": body.base64EncodedString()]])
        guard let sub = try? JSONDecoder().decode(Submit.self, from: sd) else { throw HZError.badResponse }
        for _ in 0..<3 {
            let d = try await call(s.server, "GET", "/v1/commands/\(sub.command_id)?wait=12", token: s.token)
            guard let o = (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] else { throw HZError.badResponse }
            if o["status"] as? String == "timeout" { break }
            guard o["status"] as? String == "done", let res = o["result"] as? [String: Any] else { continue }
            let st = res["status"] as? Int ?? 500
            let b = try JSONSerialization.data(withJSONObject: res["body"] ?? [:])
            guard st == 200 else { throw apiError(st, b) }
            return b
        }
        throw HZError.api(status: 0, code: "pc_offline", message: "il PC è spento o non collegato a Internet")
    }

    /// Aggiunge o aggiorna nell'archivio i PC dell'account.
    static func merge(_ list: [AccountPC], into d: inout StoreData) {
        guard let s = d.account else { return }
        for apc in list {
            guard let key = apc.lan_key else { continue }
            let auth = PCAuth.account(accountPCId: apc.id, deviceId: apc.device_id ?? s.deviceId, key: key)
            let localId = apc.catalog?.pc.id ?? "acct-" + apc.id
            if let i = d.pcs.firstIndex(where: { $0.id == localId }) {
                d.pcs[i].account = auth
                d.pcs[i].name = apc.name
                for a in apc.lan?.addresses ?? [] where !d.pcs[i].addresses.contains(a) { d.pcs[i].addresses.append(a) }
                if let c = apc.catalog, c.revision >= (d.pcs[i].catalog?.revision ?? 0) { d.pcs[i].catalog = c }
            } else {
                d.pcs.append(PCRecord(id: localId, name: apc.name, addresses: apc.lan?.addresses ?? [],
                                      port: apc.lan?.port ?? HZ.defaultPort, auth: nil, account: auth,
                                      catalog: apc.catalog, updated: Date()))
            }
        }
        // i PC tolti dall'account perdono l'accesso tramite account
        let ids = Set(list.map { $0.id })
        for i in d.pcs.indices {
            if case .account(let apc, _, _)? = d.pcs[i].account, !ids.contains(apc) { d.pcs[i].account = nil }
        }
        d.pcs.removeAll { $0.auth == nil && $0.account == nil }
        if d.selectedPC == nil || !d.pcs.contains(where: { $0.id == d.selectedPC }) { d.selectedPC = d.pcs.first?.id }
    }
}

// MARK: - operazioni usate da app, widget e Watch

enum Actions {
    /// Esegue un'azione e aggiorna l'archivio (ultimo risultato, indirizzo che ha risposto).
    static func run(pcId: String, action: String) async -> LastResult {
        let d = StoreFile.load()
        guard let pc = d.pcs.first(where: { $0.id == pcId }) else {
            return save(LastResult(text: "PC non trovato", ok: false, date: Date()))
        }
        do {
            let msg = try await PCClient.run(pc, action: action, account: d.account)
            return save(LastResult(text: msg, ok: true, date: Date()))
        } catch {
            return save(LastResult(text: error.localizedDescription, ok: false, date: Date()))
        }
    }

    static func setProfile(pcId: String, profile: String) async -> LastResult {
        let d = StoreFile.load()
        guard let pc = d.pcs.first(where: { $0.id == pcId }) else {
            return save(LastResult(text: "PC non trovato", ok: false, date: Date()))
        }
        do {
            try await PCClient.setActive(pc, profile: profile, account: d.account)
            StoreFile.update { s in
                if let i = s.pcs.firstIndex(where: { $0.id == pcId }) {
                    s.pcs[i].catalog?.active_profile = profile
                    s.pcs[i].catalog?.revision += 1      // come fa il PC: così una copia più vecchia non vince
                    s.pcs[i].updated = Date()
                }
            }
            let name = pc.catalog?.profiles.first { $0.id == profile }?.name ?? profile
            return save(LastResult(text: "Profilo \(name)", ok: true, date: Date()))
        } catch {
            return save(LastResult(text: error.localizedDescription, ok: false, date: Date()))
        }
    }

    private static func save(_ r: LastResult) -> LastResult {
        StoreFile.update { $0.last = r }
        return r
    }
}
