/*
 * Archivio di Horizon Workspace: un file JSON nel contenitore dell'App Group, letto anche dai widget.
 * Le chiavi dei dispositivi stanno qui, protette dalla cifratura del dispositivo (file protection).
 */
import Foundation
import Combine
#if canImport(WidgetKit)
import WidgetKit
#endif

enum StoreFile {
    static var url: URL {
        let base = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: HZ.appGroup)
            ?? FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: base, withIntermediateDirectories: true)
        return base.appendingPathComponent("workspace.json")
    }

    static func load() -> StoreData {
        guard let d = try? Data(contentsOf: url) else { return StoreData() }
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .secondsSince1970
        return (try? dec.decode(StoreData.self, from: d)) ?? StoreData()
    }

    static func encode(_ s: StoreData) -> Data? {
        let enc = JSONEncoder()
        enc.dateEncodingStrategy = .secondsSince1970
        return try? enc.encode(s)
    }

    static func save(_ s: StoreData) {
        guard let d = encode(s) else { return }
        #if os(iOS) || os(watchOS)
        try? d.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        #else
        try? d.write(to: url, options: .atomic)
        #endif
    }

    /// Modifica sul file (dai widget e dalle intenzioni, fuori dall'app).
    static func update(_ f: (inout StoreData) -> Void) {
        var s = load()
        f(&s)
        save(s)
    }
}

@MainActor
final class Store: ObservableObject {
    static let shared = Store()

    @Published private(set) var data: StoreData
    /// chiamato dopo ogni salvataggio (l'iPhone lo usa per aggiornare l'Apple Watch)
    var onSave: ((StoreData) -> Void)?

    private init() { data = StoreFile.load() }

    var pcs: [PCRecord] { data.pcs }
    var account: AccountSession? { data.account }

    var selected: PCRecord? {
        data.pcs.first { $0.id == data.selectedPC } ?? data.pcs.first
    }

    func reload() { data = StoreFile.load() }

    func mutate(reloadWidgets: Bool = true, _ f: (inout StoreData) -> Void) {
        var d = StoreFile.load()   // i widget possono aver scritto nel frattempo
        f(&d)
        StoreFile.save(d)
        data = d
        onSave?(d)
        #if canImport(WidgetKit)
        if reloadWidgets { WidgetCenter.shared.reloadAllTimelines() }
        #endif
    }

    /// Sostituisce tutto (l'Apple Watch quando riceve i dati dall'iPhone).
    func replace(_ d: StoreData) {
        StoreFile.save(d)
        data = d
        #if canImport(WidgetKit)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }

    func select(_ id: String) { mutate { $0.selectedPC = id } }

    func upsert(_ pc: PCRecord) {
        mutate { d in
            if let i = d.pcs.firstIndex(where: { $0.id == pc.id }) { d.pcs[i] = pc } else { d.pcs.append(pc) }
            if d.selectedPC == nil { d.selectedPC = pc.id }
        }
    }

    func update(pc id: String, _ f: @escaping (inout PCRecord) -> Void) {
        mutate { d in
            if let i = d.pcs.firstIndex(where: { $0.id == id }) { f(&d.pcs[i]) }
        }
    }

    func remove(pc id: String) {
        mutate { d in
            d.pcs.removeAll { $0.id == id }
            if d.selectedPC == id { d.selectedPC = d.pcs.first?.id }
        }
    }

    func setLast(_ text: String, ok: Bool) {
        mutate(reloadWidgets: true) { $0.last = LastResult(text: text, ok: ok, date: Date()) }
    }
}
