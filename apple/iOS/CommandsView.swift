import SwiftUI

/// Schermata principale: PC scelto, profili, musica in riproduzione e i pulsanti delle azioni.
struct CommandsView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var store: Store
    @State private var showAll = false

    var body: some View {
        NavigationStack {
            Group {
                if let pc = store.selected {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 18) {
                            ProfileChips(pc: pc)
                            if let p = pc.status?.playing { NowPlayingCard(pc: pc, playing: p, volume: pc.status?.volume) }
                            if let prof = pc.activeProfile {
                                ActionGrid(buttons: prof.items.map { button(pc, $0) })
                            } else {
                                ContentUnavailableView("Nessun profilo", systemImage: "rectangle.stack",
                                                       description: Text("Crea un profilo nella scheda Profili o sul PC."))
                            }
                            DisclosureGroup("Tutte le azioni pubblicate", isExpanded: $showAll) {
                                ActionGrid(buttons: (pc.catalog?.actions ?? []).filter { $0.available != false }.map {
                                    WidgetButton(pcId: pc.id, action: $0.id, label: $0.label, symbol: $0.symbol, confirm: $0.confirm)
                                }).padding(.top, 8)
                            }
                            .font(.headline)
                            if let e = model.lastError {
                                Label(e, systemImage: "wifi.exclamationmark").font(.footnote).foregroundStyle(.secondary)
                            }
                        }
                        .padding()
                    }
                    .refreshable { await model.refreshAll() }
                } else {
                    ContentUnavailableView {
                        Label("Nessun PC", systemImage: "desktopcomputer")
                    } description: {
                        Text("Sul PC con Horizon OS apri Horizon Workspace, poi aggiungi il PC nella scheda PC.")
                    }
                }
            }
            .navigationTitle(store.selected?.name ?? "Horizon Workspace")
            .toolbar {
                if store.pcs.count > 1 {
                    ToolbarItem(placement: .topBarTrailing) {
                        Menu {
                            ForEach(store.pcs) { pc in
                                Button { store.select(pc.id); Task { await model.refresh(pc.id) } } label: {
                                    if pc.id == store.selected?.id { Label(pc.name, systemImage: "checkmark") } else { Text(pc.name) }
                                }
                            }
                        } label: { Image(systemName: "desktopcomputer") }
                    }
                }
            }
        }
    }

    func button(_ pc: PCRecord, _ it: ProfileItem) -> WidgetButton {
        let d = pc.display(it)
        return WidgetButton(pcId: pc.id, action: it.action, label: d.label, symbol: d.symbol, confirm: d.confirm)
    }
}

struct ProfileChips: View {
    @EnvironmentObject var model: AppModel
    let pc: PCRecord

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                ForEach(pc.catalog?.profiles ?? []) { p in
                    let active = p.id == pc.activeProfile?.id
                    Button { Task { await model.setProfile(pc.id, p.id) } } label: {
                        Label(p.name, systemImage: p.symbol ?? "square.grid.2x2.fill")
                            .font(.subheadline.weight(.semibold))
                            .padding(.horizontal, 14).padding(.vertical, 8)
                            .background(active ? Color.hzAccent : Color(.secondarySystemBackground), in: Capsule())
                            .foregroundStyle(active ? Color.white : Color.primary)
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

struct NowPlayingCard: View {
    @EnvironmentObject var model: AppModel
    let pc: PCRecord
    let playing: NowPlaying
    let volume: VolumeInfo?

    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: "music.note").font(.title2).foregroundStyle(Color.hzAccent)
                .frame(width: 48, height: 48).background(Color.hzAccent.opacity(0.15), in: RoundedRectangle(cornerRadius: 12))
            VStack(alignment: .leading, spacing: 2) {
                Text(playing.title.isEmpty ? "In riproduzione" : playing.title).font(.headline).lineLimit(1)
                Text(playing.artist).font(.subheadline).foregroundStyle(.secondary).lineLimit(1)
                if let v = volume {
                    Label(v.muted ? "Muto" : "Volume \(v.level)%", systemImage: v.muted ? "speaker.slash.fill" : "speaker.wave.2.fill")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            Spacer()
            Button { model.tap(WidgetButton(pcId: pc.id, action: "media.playpause", label: "Play/Pausa", symbol: "", confirm: false)) } label: {
                Image(systemName: playing.status == "Playing" ? "pause.fill" : "play.fill").font(.title2)
            }
            .disabled(pc.action("media.playpause") == nil)
        }
        .padding(14)
        .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 18))
    }
}

struct ActionGrid: View {
    @EnvironmentObject var model: AppModel
    let buttons: [WidgetButton]

    var body: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 100), spacing: 12)], spacing: 12) {
            ForEach(buttons) { b in
                Button { model.tap(b) } label: {
                    VStack(spacing: 8) {
                        ZStack {
                            if model.busy.contains(b.id) { ProgressView() } else {
                                Image(systemName: b.symbol).font(.title2)
                            }
                        }
                        .frame(height: 30)
                        Text(b.label).font(.caption.weight(.medium)).multilineTextAlignment(.center).lineLimit(2)
                    }
                    .frame(maxWidth: .infinity, minHeight: 92)
                    .padding(.horizontal, 6)
                    .background(b.confirm ? Color.red.opacity(0.12) : Color.hzAccent.opacity(0.14),
                                in: RoundedRectangle(cornerRadius: 18))
                    .foregroundStyle(b.confirm ? Color.red : Color.primary)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(b.label)
            }
        }
    }
}
