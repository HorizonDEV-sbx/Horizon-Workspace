/*
 * Dati di Horizon Workspace condivisi da app iPhone, widget, app Watch e complicazioni.
 * Il formato del catalogo è quello dell'agente del PC (Horizon-OS apps/workspace/agent.py).
 */
import Foundation

struct ActionInfo: Codable, Hashable, Identifiable {
    var id: String
    var label: String
    var symbol: String
    var group: String
    var confirm: Bool
    var available: Bool?
}

struct ProfileItem: Codable, Hashable {
    var action: String
    var label: String?
    var symbol: String?
}

struct Profile: Codable, Hashable, Identifiable {
    var id: String
    var name: String
    var symbol: String?
    var items: [ProfileItem]
}

struct PCInfo: Codable, Hashable {
    var id: String
    var name: String
    var version: String?
}

struct Catalog: Codable, Hashable {
    var pc: PCInfo
    var revision: Int
    var actions: [ActionInfo]
    var profiles: [Profile]
    var active_profile: String
}

struct NowPlaying: Codable, Hashable {
    var status: String
    var artist: String
    var title: String
}

struct VolumeInfo: Codable, Hashable {
    var level: Int
    var muted: Bool
}

struct PCStatus: Codable, Hashable {
    var playing: NowPlaying?
    var volume: VolumeInfo?
    var active_profile: String?
    var revision: Int?
}

/// Come il dispositivo firma le richieste per quel PC.
enum PCAuth: Codable, Hashable {
    /// abbinato con il codice di 6 cifre
    case code(deviceId: String, key: String)
    /// dispositivo di Horizon Account (chiave data dal server, approvato sul PC)
    case account(accountPCId: String, deviceId: String, key: String)

    var headerDevice: String {
        switch self {
        case .code(let d, _): return d
        case .account(_, let d, _): return "acct:" + d
        }
    }

    var keyData: Data {
        switch self {
        case .code(_, let k), .account(_, _, let k): return Data(base64Encoded: k) ?? Data()
        }
    }
}

struct PCRecord: Codable, Hashable, Identifiable {
    var id: String              // id locale del PC (catalog.pc.id)
    var name: String
    var addresses: [String]     // indirizzi in rete locale, il primo è l'ultimo che ha risposto
    var port: Int
    var auth: PCAuth?           // abbinamento con il codice
    var account: PCAuth?        // accesso tramite Horizon Account
    var catalog: Catalog?
    var status: PCStatus?
    var updated: Date?

    var activeProfile: Profile? {
        guard let c = catalog else { return nil }
        return c.profiles.first { $0.id == c.active_profile } ?? c.profiles.first
    }

    func action(_ id: String) -> ActionInfo? { catalog?.actions.first { $0.id == id } }

    /// Etichetta e simbolo di un elemento di profilo (quelli scelti sull'iPhone vincono su quelli del PC).
    func display(_ item: ProfileItem) -> (label: String, symbol: String, confirm: Bool) {
        let a = action(item.action)
        return (item.label ?? a?.label ?? item.action, item.symbol ?? a?.symbol ?? "questionmark", a?.confirm ?? false)
    }
}

struct AccountSession: Codable, Hashable {
    var server: String
    var email: String
    var token: String
    var deviceId: String
}

struct LastResult: Codable, Hashable {
    var text: String
    var ok: Bool
    var date: Date
}

struct StoreData: Codable {
    var pcs: [PCRecord] = []
    var selectedPC: String?
    var account: AccountSession?
    var last: LastResult?
}

enum HZ {
    /// dal Info.plist (impostazione HZ_APP_GROUP in Config/Base.xcconfig)
    static let appGroup = Bundle.main.object(forInfoDictionaryKey: "HZAppGroup") as? String ?? "group.org.horizon.workspace"
    static let urlScheme = "horizonws"
    static let defaultPort = 47810
    static let discoveryPort: UInt16 = 47811
    static let accent = "CC4DF0"

    /// horizonws://run?pc=ID&action=ID — apre l'app e (dopo conferma, se serve) esegue l'azione
    static func runURL(pc: String, action: String) -> URL {
        var c = URLComponents()
        c.scheme = urlScheme
        c.host = "run"
        c.queryItems = [URLQueryItem(name: "pc", value: pc), URLQueryItem(name: "action", value: action)]
        return c.url!
    }

    static func profileURL(pc: String, profile: String) -> URL {
        var c = URLComponents()
        c.scheme = urlScheme
        c.host = "profile"
        c.queryItems = [URLQueryItem(name: "pc", value: pc), URLQueryItem(name: "profile", value: profile)]
        return c.url!
    }
}
