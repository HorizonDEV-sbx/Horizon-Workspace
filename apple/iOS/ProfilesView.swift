import SwiftUI

/// Profili widget: set di azioni (Gioco, Musica, …). Si salvano sul PC, così valgono anche per l'app del PC,
/// per gli altri iPhone e per l'Apple Watch.
struct ProfilesView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var store: Store
    @State private var editing: Profile?
    @State private var isNew = false

    var body: some View {
        NavigationStack {
            Group {
                if let pc = store.selected, let cat = pc.catalog {
                    List {
                        Section {
                            ForEach(cat.profiles) { p in
                                Button { isNew = false; editing = p } label: {
                                    HStack {
                                        Image(systemName: p.symbol ?? "square.grid.2x2.fill").foregroundStyle(Color.hzAccent).frame(width: 28)
                                        VStack(alignment: .leading) {
                                            Text(p.name).foregroundStyle(Color.primary)
                                            Text("\(p.items.count) azioni").font(.caption).foregroundStyle(Color.secondary)
                                        }
                                        Spacer()
                                        if p.id == cat.active_profile {
                                            Text("Attivo").font(.caption.weight(.semibold)).foregroundStyle(Color.hzAccent)
                                        }
                                    }
                                }
                                .swipeActions {
                                    Button("Attiva") { Task { await model.setProfile(pc.id, p.id) } }.tint(.hzAccent)
                                }
                            }
                            .onDelete { idx in
                                var ps = cat.profiles
                                ps.remove(atOffsets: idx)
                                Task { _ = await model.saveProfiles(pc.id, ps) }
                            }
                            .onMove { from, to in
                                var ps = cat.profiles
                                ps.move(fromOffsets: from, toOffset: to)
                                Task { _ = await model.saveProfiles(pc.id, ps) }
                            }
                        } footer: {
                            Text("Il profilo attivo è quello che vedi nei widget e sull'Apple Watch. Lo cambi da qui, dal widget, dall'orologio o dall'app Horizon Workspace sul PC.")
                        }
                    }
                    .toolbar {
                        ToolbarItem(placement: .topBarLeading) { EditButton() }
                        ToolbarItem(placement: .topBarTrailing) {
                            Button { isNew = true; editing = Profile(id: "p-" + String(UUID().uuidString.prefix(8)).lowercased(), name: "Nuovo profilo", symbol: "star.fill", items: []) } label: {
                                Image(systemName: "plus")
                            }
                            .disabled(cat.profiles.count >= 12)
                        }
                    }
                    .sheet(item: $editing) { p in
                        ProfileEditor(pc: pc, profile: p, isNew: isNew)
                    }
                } else {
                    ContentUnavailableView("Nessun PC", systemImage: "desktopcomputer",
                                           description: Text("Aggiungi un PC nella scheda PC."))
                }
            }
            .navigationTitle("Profili widget")
        }
    }
}

struct ProfileEditor: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let pc: PCRecord
    @State var profile: Profile
    let isNew: Bool
    @State private var picking = false
    @State private var saving = false

    static let symbols = ["star.fill", "gamecontroller.fill", "music.note", "desktopcomputer", "tv.fill", "moon.fill",
                          "briefcase.fill", "headphones", "film.fill", "house.fill", "bolt.fill", "sparkles"]

    var body: some View {
        NavigationStack {
            Form {
                Section("Nome") {
                    TextField("Nome del profilo", text: $profile.name)
                    ScrollView(.horizontal, showsIndicators: false) {
                        HStack {
                            ForEach(Self.symbols, id: \.self) { s in
                                Image(systemName: s).font(.title3).frame(width: 40, height: 40)
                                    .background(profile.symbol == s ? Color.hzAccent.opacity(0.25) : .clear, in: Circle())
                                    .onTapGesture { profile.symbol = s }
                            }
                        }
                    }
                }
                Section {
                    ForEach($profile.items, id: \.action) { $it in
                        let d = pc.display(it)
                        HStack {
                            Image(systemName: d.symbol).frame(width: 28).foregroundStyle(Color.hzAccent)
                            TextField(pc.action(it.action)?.label ?? it.action, text: Binding(
                                get: { it.label ?? "" }, set: { it.label = $0.isEmpty ? nil : $0 }))
                        }
                    }
                    .onDelete { profile.items.remove(atOffsets: $0) }
                    .onMove { profile.items.move(fromOffsets: $0, toOffset: $1) }
                    Button { picking = true } label: { Label("Aggiungi azione", systemImage: "plus.circle.fill") }
                        .disabled(profile.items.count >= 16)
                } header: { Text("Azioni") } footer: {
                    Text("Tocca il nome per cambiare l'etichetta nei widget. I widget piccoli mostrano le prime 4 azioni, quelli medi 4–8, i grandi fino a 12.")
                }
            }
            .environment(\.editMode, .constant(.active))
            .navigationTitle(isNew ? "Nuovo profilo" : profile.name)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Annulla") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Salva") {
                        saving = true
                        var ps = pc.catalog?.profiles ?? []
                        if let i = ps.firstIndex(where: { $0.id == profile.id }) { ps[i] = profile } else { ps.append(profile) }
                        Task {
                            if await model.saveProfiles(pc.id, ps) { dismiss() }
                            saving = false
                        }
                    }
                    .disabled(saving || profile.name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .sheet(isPresented: $picking) {
                ActionPicker(pc: pc, exclude: Set(profile.items.map(\.action))) { profile.items.append(ProfileItem(action: $0)) }
            }
        }
    }
}

struct ActionPicker: View {
    @Environment(\.dismiss) private var dismiss
    let pc: PCRecord
    let exclude: Set<String>
    let pick: (String) -> Void

    var body: some View {
        NavigationStack {
            let actions = (pc.catalog?.actions ?? []).filter { !exclude.contains($0.id) && $0.available != false }
            let groups = Dictionary(grouping: actions, by: \.group)
            List {
                ForEach(groups.keys.sorted(), id: \.self) { g in
                    Section(g) {
                        ForEach(groups[g] ?? []) { a in
                            Button { pick(a.id); dismiss() } label: {
                                Label { Text(a.label).foregroundStyle(Color.primary) } icon: { Image(systemName: a.symbol).foregroundStyle(Color.hzAccent) }
                            }
                        }
                    }
                }
            }
            .overlay {
                if actions.isEmpty {
                    ContentUnavailableView("Nessuna azione", systemImage: "square.dashed",
                                           description: Text("Sul PC, in Horizon Workspace, scegli quali app, giochi e comandi pubblicare."))
                }
            }
            .navigationTitle("Aggiungi azione")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Chiudi") { dismiss() } } }
        }
    }
}
