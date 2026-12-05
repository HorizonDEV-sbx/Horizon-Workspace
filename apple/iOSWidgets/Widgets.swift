/*
 * Widget di Horizon Workspace per la schermata Home e la schermata di blocco dell'iPhone.
 * I pulsanti eseguono l'azione sul PC senza aprire l'app (App Intents, iOS 17). Le azioni che chiedono
 * conferma (spegni, riavvia, sospendi) aprono l'app, che chiede conferma.
 */
import SwiftUI
import WidgetKit
import AppIntents

let hzAccent = Color(red: 0xCC / 255, green: 0x4D / 255, blue: 0xF0 / 255)

@main
struct HorizonWidgets: WidgetBundle {
    var body: some Widget {
        ProfileWidget()
        SingleActionWidget()
    }
}

// MARK: - profilo (Home: piccolo, medio, grande; blocco: rettangolare, in linea)

struct ProfileEntry: TimelineEntry {
    let date: Date
    let snap: ProfileSnapshot?
}

struct ProfileProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> ProfileEntry { ProfileEntry(date: .now, snap: .placeholder) }
    func snapshot(for c: ProfileWidgetIntent, in context: Context) async -> ProfileEntry {
        ProfileEntry(date: .now, snap: ProfileSnapshot.resolve(c.profile) ?? (context.isPreview ? .placeholder : nil))
    }
    func timeline(for c: ProfileWidgetIntent, in context: Context) async -> Timeline<ProfileEntry> {
        Timeline(entries: [ProfileEntry(date: .now, snap: ProfileSnapshot.resolve(c.profile))],
                 policy: .after(.now.addingTimeInterval(30 * 60)))
    }
}

struct ProfileWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "org.horizon.workspace.profile", intent: ProfileWidgetIntent.self,
                               provider: ProfileProvider()) { e in
            ProfileWidgetView(entry: e).containerBackground(for: .widget) { Color(.systemBackground) }
        }
        .configurationDisplayName("Profilo")
        .description("Le azioni del profilo attivo (o di quello che scegli) sul PC con Horizon OS.")
        .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .accessoryRectangular, .accessoryInline])
    }
}

struct ActionButton: View {
    let b: WidgetButton
    var compact = false

    var body: some View {
        if b.confirm {
            Link(destination: HZ.runURL(pc: b.pcId, action: b.action)) { label }
        } else {
            Button(intent: RunActionIntent(pc: b.pcId, action: b.action)) { label }.buttonStyle(.plain)
        }
    }

    var label: some View {
        VStack(spacing: 4) {
            Image(systemName: b.symbol).font(compact ? .body : .title3)
            if !compact { Text(b.label).font(.caption2.weight(.medium)).lineLimit(1).minimumScaleFactor(0.7) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(b.confirm ? Color.red.opacity(0.15) : hzAccent.opacity(0.16), in: RoundedRectangle(cornerRadius: 14))
        .foregroundStyle(b.confirm ? Color.red : Color.primary)
    }
}

struct ProfileWidgetView: View {
    @Environment(\.widgetFamily) var family
    let entry: ProfileEntry

    var body: some View {
        if let s = entry.snap {
            switch family {
            case .accessoryInline:
                Label("\(s.profileName) · \(s.pcName)", systemImage: s.profileSymbol)
            case .accessoryRectangular:
                VStack(alignment: .leading, spacing: 4) {
                    Text(s.profileName).font(.headline).widgetAccentable()
                    HStack(spacing: 6) {
                        ForEach(s.buttons.prefix(3)) { b in
                            if b.confirm {
                                Link(destination: HZ.runURL(pc: b.pcId, action: b.action)) { rectIcon(b) }
                            } else {
                                Button(intent: RunActionIntent(pc: b.pcId, action: b.action)) { rectIcon(b) }.buttonStyle(.plain)
                            }
                        }
                    }
                }
            default:
                home(s)
            }
        } else {
            VStack(spacing: 6) {
                Image(systemName: "desktopcomputer").font(.title2).foregroundStyle(hzAccent)
                Text("Apri Horizon Workspace e aggiungi un PC").font(.caption).multilineTextAlignment(.center)
            }
        }
    }

    func rectIcon(_ b: WidgetButton) -> some View {
        Image(systemName: b.symbol).font(.body).frame(maxWidth: .infinity, minHeight: 26)
            .background(.fill.tertiary, in: RoundedRectangle(cornerRadius: 8))
    }

    @ViewBuilder func home(_ s: ProfileSnapshot) -> some View {
        let (cols, rows) = family == .systemSmall ? (2, 2) : family == .systemMedium ? (4, 2) : (3, 4)
        let items = Array(s.buttons.prefix(cols * rows))
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 6) {
                Image(systemName: s.profileSymbol).foregroundStyle(hzAccent)
                Text(s.profileName).font(.subheadline.weight(.semibold)).lineLimit(1)
                Spacer(minLength: 0)
                if let next = s.nextProfile, family != .systemSmall {
                    Button(intent: SetProfileIntent(pc: s.pcId, profile: next)) {
                        Image(systemName: "arrow.triangle.2.circlepath").font(.caption.weight(.bold))
                    }
                    .buttonStyle(.plain).foregroundStyle(hzAccent)
                }
            }
            if items.isEmpty {
                Text("Profilo vuoto: aggiungi azioni nell'app").font(.caption).foregroundStyle(.secondary)
                Spacer()
            } else {
                Grid(horizontalSpacing: 8, verticalSpacing: 8) {
                    ForEach(0..<rows, id: \.self) { r in
                        GridRow {
                            ForEach(0..<cols, id: \.self) { c in
                                let i = r * cols + c
                                if i < items.count { ActionButton(b: items[i], compact: family == .systemSmall) }
                                else { Color.clear }
                            }
                        }
                    }
                }
            }
            if family == .systemLarge, let l = s.last {
                Label(l.text, systemImage: l.ok ? "checkmark.circle" : "exclamationmark.triangle")
                    .font(.caption2).foregroundStyle(.secondary).lineLimit(1)
            }
        }
    }
}

// MARK: - una sola azione (Home piccolo, blocco circolare)

struct SingleEntry: TimelineEntry {
    let date: Date
    let button: WidgetButton?
}

struct SingleProvider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> SingleEntry { SingleEntry(date: .now, button: ProfileSnapshot.placeholder.buttons[0]) }
    func snapshot(for c: ActionWidgetIntent, in context: Context) async -> SingleEntry {
        SingleEntry(date: .now, button: WidgetButton.resolve(c.action) ?? ProfileSnapshot.placeholder.buttons[0])
    }
    func timeline(for c: ActionWidgetIntent, in context: Context) async -> Timeline<SingleEntry> {
        Timeline(entries: [SingleEntry(date: .now, button: WidgetButton.resolve(c.action))], policy: .never)
    }
}

struct SingleActionWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "org.horizon.workspace.action", intent: ActionWidgetIntent.self,
                               provider: SingleProvider()) { e in
            SingleView(entry: e).containerBackground(for: .widget) { Color(.systemBackground) }
        }
        .configurationDisplayName("Azione")
        .description("Un pulsante per una sola azione sul PC.")
        .supportedFamilies([.systemSmall, .accessoryCircular])
    }
}

struct SingleView: View {
    @Environment(\.widgetFamily) var family
    let entry: SingleEntry

    var body: some View {
        if let b = entry.button {
            if family == .accessoryCircular {
                Group {
                    if b.confirm {
                        Link(destination: HZ.runURL(pc: b.pcId, action: b.action)) { circle(b) }
                    } else {
                        Button(intent: RunActionIntent(pc: b.pcId, action: b.action)) { circle(b) }.buttonStyle(.plain)
                    }
                }
            } else {
                ActionButton(b: b)
            }
        } else {
            Image(systemName: "desktopcomputer").foregroundStyle(hzAccent)
        }
    }

    func circle(_ b: WidgetButton) -> some View {
        ZStack {
            AccessoryWidgetBackground()
            Image(systemName: b.symbol).font(.title3)
        }
        .widgetLabel(b.label)
    }
}
