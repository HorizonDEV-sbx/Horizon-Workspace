/*
 * Intenzioni (App Intents): i pulsanti dei widget, la configurazione dei widget e delle complicazioni,
 * e le azioni di Horizon Workspace in Comandi rapidi, Siri e nel tasto Azione.
 */
import AppIntents
import Foundation
#if canImport(WidgetKit)
import WidgetKit
#endif

// MARK: - entità

struct PCEntity: AppEntity {
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "PC"
    static var defaultQuery = PCQuery()
    var id: String
    var name: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)") }
}

struct PCQuery: EntityQuery {
    func entities(for identifiers: [String]) async throws -> [PCEntity] {
        StoreFile.load().pcs.filter { identifiers.contains($0.id) }.map { PCEntity(id: $0.id, name: $0.name) }
    }
    func suggestedEntities() async throws -> [PCEntity] {
        StoreFile.load().pcs.map { PCEntity(id: $0.id, name: $0.name) }
    }
}

/// Profilo di un PC: id "pc|profilo"
struct ProfileEntity: AppEntity {
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Profilo widget"
    static var defaultQuery = ProfileQuery()
    var id: String
    var name: String
    var pcName: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(name)", subtitle: "\(pcName)") }

    var pcId: String { String(id.split(separator: "|", maxSplits: 1).first ?? "") }
    var profileId: String { String(id.split(separator: "|", maxSplits: 1).last ?? "") }
}

struct ProfileQuery: EntityQuery {
    static func all() -> [ProfileEntity] {
        StoreFile.load().pcs.flatMap { pc in
            (pc.catalog?.profiles ?? []).map { ProfileEntity(id: pc.id + "|" + $0.id, name: $0.name, pcName: pc.name) }
        }
    }
    func entities(for identifiers: [String]) async throws -> [ProfileEntity] { Self.all().filter { identifiers.contains($0.id) } }
    func suggestedEntities() async throws -> [ProfileEntity] { Self.all() }
}

/// Azione pubblicata da un PC: id "pc|azione"
struct ActionEntity: AppEntity {
    static var typeDisplayRepresentation: TypeDisplayRepresentation = "Azione sul PC"
    static var defaultQuery = ActionQuery()
    var id: String
    var name: String
    var symbol: String
    var pcName: String
    var displayRepresentation: DisplayRepresentation {
        DisplayRepresentation(title: "\(name)", subtitle: "\(pcName)", image: .init(systemName: symbol))
    }

    var pcId: String { String(id.split(separator: "|", maxSplits: 1).first ?? "") }
    var actionId: String { String(id.split(separator: "|", maxSplits: 1).last ?? "") }
}

struct ActionQuery: EntityStringQuery {
    static func all() -> [ActionEntity] {
        StoreFile.load().pcs.flatMap { pc in
            (pc.catalog?.actions ?? []).map { ActionEntity(id: pc.id + "|" + $0.id, name: $0.label, symbol: $0.symbol, pcName: pc.name) }
        }
    }
    func entities(for identifiers: [String]) async throws -> [ActionEntity] { Self.all().filter { identifiers.contains($0.id) } }
    func suggestedEntities() async throws -> [ActionEntity] { Self.all() }
    func entities(matching string: String) async throws -> [ActionEntity] {
        Self.all().filter { $0.name.localizedCaseInsensitiveContains(string) }
    }
}

// MARK: - azioni

/// Pulsante dei widget: esegue un'azione senza aprire l'app.
struct RunActionIntent: AppIntent {
    static var title: LocalizedStringResource = "Esegui sul PC"
    static var isDiscoverable = false
    static var openAppWhenRun = false

    @Parameter(title: "PC") var pcId: String
    @Parameter(title: "Azione") var actionId: String

    init() {}
    init(pc: String, action: String) {
        pcId = pc
        actionId = action
    }

    func perform() async throws -> some IntentResult {
        _ = await Actions.run(pcId: pcId, action: actionId)
        return .result()
    }
}

/// Pulsante dei widget: cambia il profilo attivo del PC.
struct SetProfileIntent: AppIntent {
    static var title: LocalizedStringResource = "Cambia profilo"
    static var isDiscoverable = false
    static var openAppWhenRun = false

    @Parameter(title: "PC") var pcId: String
    @Parameter(title: "Profilo") var profileId: String

    init() {}
    init(pc: String, profile: String) {
        pcId = pc
        profileId = profile
    }

    func perform() async throws -> some IntentResult {
        _ = await Actions.setProfile(pcId: pcId, profile: profileId)
        return .result()
    }
}

/// Per Comandi rapidi, Siri e il tasto Azione.
struct HorizonActionIntent: AppIntent {
    static var title: LocalizedStringResource = "Azione di Horizon Workspace"
    static var description = IntentDescription("Esegue sul PC con Horizon OS un'azione pubblicata in Horizon Workspace.")
    static var openAppWhenRun = false

    @Parameter(title: "Azione") var action: ActionEntity

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let r = await Actions.run(pcId: action.pcId, action: action.actionId)
        return .result(dialog: "\(r.text)")
    }
}

struct HorizonProfileIntent: AppIntent {
    static var title: LocalizedStringResource = "Profilo di Horizon Workspace"
    static var description = IntentDescription("Attiva un profilo widget sul PC con Horizon OS.")
    static var openAppWhenRun = false

    @Parameter(title: "Profilo") var profile: ProfileEntity

    func perform() async throws -> some IntentResult & ProvidesDialog {
        let r = await Actions.setProfile(pcId: profile.pcId, profile: profile.profileId)
        return .result(dialog: "\(r.text)")
    }
}

// MARK: - configurazione dei widget

struct ProfileWidgetIntent: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "Profilo"
    static var description = IntentDescription("Le azioni di un profilo di Horizon Workspace.")

    @Parameter(title: "Profilo", description: "Lascia vuoto per il profilo attivo del PC scelto nell'app.")
    var profile: ProfileEntity?

    init() {}
    init(profile: ProfileEntity?) { self.profile = profile }
}

struct ActionWidgetIntent: WidgetConfigurationIntent {
    static var title: LocalizedStringResource = "Azione"
    static var description = IntentDescription("Una sola azione sul PC.")

    @Parameter(title: "Azione") var action: ActionEntity?

    init() {}
    init(action: ActionEntity?) { self.action = action }
}

// MARK: - cosa mostra un widget

struct WidgetButton: Hashable, Identifiable {
    var pcId: String
    var action: String
    var label: String
    var symbol: String
    var confirm: Bool
    var id: String { pcId + "|" + action }
}

struct ProfileSnapshot: Hashable {
    var pcId: String
    var pcName: String
    var profileId: String
    var profileName: String
    var profileSymbol: String
    var nextProfile: String?
    var buttons: [WidgetButton]
    var last: LastResult?

    /// Profilo scelto nel widget, oppure quello attivo del PC selezionato nell'app.
    static func resolve(_ entity: ProfileEntity?) -> ProfileSnapshot? {
        let d = StoreFile.load()
        let pc: PCRecord?
        if let e = entity { pc = d.pcs.first { $0.id == e.pcId } } else {
            pc = d.pcs.first { $0.id == d.selectedPC } ?? d.pcs.first
        }
        guard let pc, let cat = pc.catalog else { return nil }
        let prof = entity.flatMap { e in cat.profiles.first { $0.id == e.profileId } } ?? pc.activeProfile
        guard let prof else { return nil }
        let i = cat.profiles.firstIndex(of: prof) ?? 0
        let next = cat.profiles.count > 1 ? cat.profiles[(i + 1) % cat.profiles.count].id : nil
        let buttons = prof.items.map { it -> WidgetButton in
            let disp = pc.display(it)
            return WidgetButton(pcId: pc.id, action: it.action, label: disp.label, symbol: disp.symbol, confirm: disp.confirm)
        }
        return ProfileSnapshot(pcId: pc.id, pcName: pc.name, profileId: prof.id, profileName: prof.name,
                               profileSymbol: prof.symbol ?? "square.grid.2x2.fill", nextProfile: next,
                               buttons: buttons, last: d.last)
    }

    static let placeholder = ProfileSnapshot(
        pcId: "", pcName: "PC Horizon", profileId: "musica", profileName: "Musica", profileSymbol: "music.note",
        nextProfile: nil,
        buttons: [("media.playpause", "Play/Pausa", "playpause.fill"), ("media.previous", "Precedente", "backward.fill"),
                  ("media.next", "Successivo", "forward.fill"), ("volume.down", "Volume −", "speaker.wave.1.fill"),
                  ("volume.up", "Volume +", "speaker.wave.3.fill"), ("volume.mute", "Muto", "speaker.slash.fill")]
            .map { WidgetButton(pcId: "", action: $0.0, label: $0.1, symbol: $0.2, confirm: false) },
        last: nil)
}

extension WidgetButton {
    static func resolve(_ entity: ActionEntity?) -> WidgetButton? {
        let d = StoreFile.load()
        if let e = entity, let pc = d.pcs.first(where: { $0.id == e.pcId }), let a = pc.action(e.actionId) {
            return WidgetButton(pcId: pc.id, action: a.id, label: a.label, symbol: a.symbol, confirm: a.confirm)
        }
        // senza scelta: la prima azione del profilo attivo
        return ProfileSnapshot.resolve(nil)?.buttons.first
    }
}
