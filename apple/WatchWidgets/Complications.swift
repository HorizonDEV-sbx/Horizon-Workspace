/*
 * Complicazioni di Horizon Workspace per Apple Watch (anche nella pila intelligente).
 * Toccandole si apre l'app sull'azione o sul profilo scelto (watchOS non ha pulsanti nelle complicazioni).
 */
import SwiftUI
import WidgetKit
import AppIntents

let hzAccent = Color(red: 0xCC / 255, green: 0x4D / 255, blue: 0xF0 / 255)

@main
struct HorizonComplications: WidgetBundle {
    var body: some Widget {
        ActionComplication()
        ProfileComplication()
    }
}

// MARK: - una azione (circolare, angolo, in linea)

struct ActionEntry: TimelineEntry {
    let date: Date
    let button: WidgetButton?
}

struct ActionProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> ActionEntry { ActionEntry(date: .now, button: ProfileSnapshot.placeholder.buttons[0]) }
    func snapshot(for c: ActionWidgetIntent, in context: Context) async -> ActionEntry {
        ActionEntry(date: .now, button: WidgetButton.resolve(c.action) ?? ProfileSnapshot.placeholder.buttons[0])
    }
    func timeline(for c: ActionWidgetIntent, in context: Context) async -> Timeline<ActionEntry> {
        Timeline(entries: [ActionEntry(date: .now, button: WidgetButton.resolve(c.action))], policy: .never)
    }
    /// watchOS non ha un editor delle opzioni: proponiamo le azioni del profilo attivo già pronte.
    func recommendations() -> [AppIntentRecommendation<ActionWidgetIntent>] {
        let all = ActionQuery.all()
        let active = ProfileSnapshot.resolve(nil)?.buttons.map(\.id) ?? []
        let ordered = active.compactMap { id in all.first { $0.id == id } } + all.filter { !active.contains($0.id) }
        return ordered.prefix(12).map { AppIntentRecommendation(intent: ActionWidgetIntent(action: $0), description: String($0.name)) }
    }
}

struct ActionComplication: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "org.horizon.workspace.watch.action", intent: ActionWidgetIntent.self,
                               provider: ActionProvider()) { e in
            ActionComplicationView(entry: e).containerBackground(for: .widget) { Color.clear }
        }
        .configurationDisplayName("Azione sul PC")
        .description("Apre Horizon Workspace ed esegue l'azione.")
        .supportedFamilies([.accessoryCircular, .accessoryCorner, .accessoryInline])
    }
}

struct ActionComplicationView: View {
    @Environment(\.widgetFamily) var family
    let entry: ActionEntry

    var body: some View {
        let b = entry.button
        Group {
            switch family {
            case .accessoryInline:
                Label(b?.label ?? "Horizon", systemImage: b?.symbol ?? "desktopcomputer")
            case .accessoryCorner:
                Image(systemName: b?.symbol ?? "desktopcomputer").font(.title3)
                    .widgetLabel(b?.label ?? "Horizon")
            default:
                ZStack {
                    AccessoryWidgetBackground()
                    Image(systemName: b?.symbol ?? "desktopcomputer").font(.title3).widgetAccentable()
                }
            }
        }
        .widgetURL(b.map { HZ.runURL(pc: $0.pcId, action: $0.action) })
    }
}

// MARK: - profilo (rettangolare)

struct ProfileEntry: TimelineEntry {
    let date: Date
    let snap: ProfileSnapshot?
}

struct ProfileProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> ProfileEntry { ProfileEntry(date: .now, snap: .placeholder) }
    func snapshot(for c: ProfileWidgetIntent, in context: Context) async -> ProfileEntry {
        ProfileEntry(date: .now, snap: ProfileSnapshot.resolve(c.profile) ?? .placeholder)
    }
    func timeline(for c: ProfileWidgetIntent, in context: Context) async -> Timeline<ProfileEntry> {
        Timeline(entries: [ProfileEntry(date: .now, snap: ProfileSnapshot.resolve(c.profile))],
                 policy: .after(.now.addingTimeInterval(30 * 60)))
    }
    func recommendations() -> [AppIntentRecommendation<ProfileWidgetIntent>] {
        [AppIntentRecommendation(intent: ProfileWidgetIntent(profile: nil), description: String("Profilo attivo"))]
            + ProfileQuery.all().prefix(8).map { AppIntentRecommendation(intent: ProfileWidgetIntent(profile: $0), description: String($0.name)) }
    }
}

struct ProfileComplication: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "org.horizon.workspace.watch.profile", intent: ProfileWidgetIntent.self,
                               provider: ProfileProvider()) { e in
            ProfileComplicationView(entry: e).containerBackground(for: .widget) { Color.clear }
        }
        .configurationDisplayName("Profilo")
        .description("Il profilo di Horizon Workspace e le sue prime azioni.")
        .supportedFamilies([.accessoryRectangular])
    }
}

struct ProfileComplicationView: View {
    let entry: ProfileEntry

    var body: some View {
        if let s = entry.snap {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 4) {
                    Image(systemName: s.profileSymbol)
                    Text(s.profileName).font(.headline).lineLimit(1)
                }
                .widgetAccentable()
                Text(s.pcName).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                HStack(spacing: 8) {
                    ForEach(s.buttons.prefix(4)) { Image(systemName: $0.symbol).font(.caption) }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .widgetURL(HZ.profileURL(pc: s.pcId, profile: s.profileId))
        } else {
            Label("Horizon Workspace", systemImage: "desktopcomputer")
        }
    }
}
