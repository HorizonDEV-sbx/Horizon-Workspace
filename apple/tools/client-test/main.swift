// Prova del codice di rete delle app (Shared/) su macOS, contro il servizio di prova di Horizon-OS:
//   python3 tests/workspace-test.py --keep          (in Horizon-OS: agente 47910, server 18090)
//   swiftc -o /tmp/hzw-client-test apple/Shared/{Models,Store,Client}.swift apple/tools/client-test/main.swift
//   HZW_ADMIN_TOKEN=<cartella dei registri>/config/horizon-workspace/admin-token /tmp/hzw-client-test
import Foundation
let T = ProcessInfo.processInfo.environment["HZW_ADMIN_TOKEN"] ?? "admin-token"
let admin = try! String(contentsOfFile: T, encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines)
func local(_ path: String, _ body: [String: Any]) async throws -> [String: Any] {
    var r = URLRequest(url: URL(string: "http://127.0.0.1:47910" + path)!)
    r.httpMethod = "POST"; r.setValue(admin, forHTTPHeaderField: "X-HW-Admin")
    r.httpBody = try JSONSerialization.data(withJSONObject: body)
    let (d, _) = try await URLSession.shared.data(for: r)
    return (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:]
}
var fails = 0
func check(_ ok: Bool, _ s: String) { print(ok ? "  ok  " : "  NO  ", s); if !ok { fails += 1 } }
do {
    do {
        let code = try await local("/local/pairing/start", [:])["code"] as! String
        // approva quando compare la richiesta
        _ = Task.detached {
            for _ in 0..<30 {
                try await Task.sleep(nanoseconds: 300_000_000)
                var r = URLRequest(url: URL(string: "http://127.0.0.1:47910/local/state")!); r.setValue(admin, forHTTPHeaderField: "X-HW-Admin")
                let (d, _) = try await URLSession.shared.data(for: r)
                let st = try JSONSerialization.jsonObject(with: d) as! [String: Any]
                if let p = (st["pending"] as? [[String: Any]])?.first { _ = try await local("/local/pairing/decide", ["id": p["id"]!, "allow": true]); return }
            }
        }
        var pc = try await PCClient.pair(host: "127.0.0.1", port: 47910, code: code, deviceName: "Swift test", kind: "phone") { print("  ..  in attesa di approvazione") }
        check(pc.catalog != nil, "abbinato da Swift (CryptoKit ↔ Python), catalogo con \(pc.catalog?.actions.count ?? 0) azioni")
        let msg = try await PCClient.run(pc, action: "media.next", account: nil)
        check(msg == "Brano successivo", "azione firmata da Swift: \(msg)")
        let st = try await PCClient.status(pc, account: nil)
        check(st.playing != nil, "stato: \(st.playing?.title ?? "-")")
        var profs = pc.catalog!.profiles
        profs[0].items.append(ProfileItem(action: "system.lock", label: "Blocca", symbol: "lock"))
        let cat = try await PCClient.saveProfiles(pc, profs, active: profs[0].id, account: nil)
        check(cat.profiles[0].items.last?.label == "Blocca", "profilo modificato da Swift")
        do { _ = try await PCClient.run(pc, action: "steam:999", account: nil); check(false, "azione non pubblicata") }
        catch let e as HZError { check(e.code == "not_published", "azione non pubblicata rifiutata: \(e.localizedDescription)") }
        // account
        let s = try await Account.login(server: "http://127.0.0.1:18090", email: "prova@example.org", password: "password-di-prova", register: false, deviceName: "Swift account", kind: "phone")
        var d = StoreData(); d.pcs = [pc]; d.account = s
        let list = try await Account.pcs(s)
        Account.merge(list, into: &d)
        check(d.pcs.count == 1 && d.pcs[0].account != nil, "PC dell'account unito a quello abbinato")
        pc = d.pcs[0]; pc.auth = nil
        do { _ = try await PCClient.run(pc, action: "media.next", account: s) } catch let e as HZError {
            check(e.code == "approval_required", "dispositivo dell'account da approvare: \(e.localizedDescription)")
        }
        if case .account(_, let did, _)? = pc.account { _ = try await local("/local/account/decide", ["id": did, "allow": true]) }
        check((try? await PCClient.run(pc, action: "volume.up", account: s)) != nil, "azione con chiave dell'account in rete locale")
        pc.addresses = ["10.255.255.1"]   // PC irraggiungibile: deve passare dal server
        let m2 = try await PCClient.run(pc, action: "media.previous", account: s)
        check(m2 == "Brano precedente", "azione tramite il server (fuori casa): \(m2)")
    } catch { print("errore:", error); fails += 1 }
}
print(fails == 0 ? "tutto ok" : "\(fails) falliti")
exit(fails == 0 ? 0 : 1)
