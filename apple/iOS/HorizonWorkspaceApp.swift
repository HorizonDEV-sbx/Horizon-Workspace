import SwiftUI

@main
struct HorizonWorkspaceApp: App {
    @StateObject private var model = AppModel()
    @Environment(\.scenePhase) private var phase

    init() { WatchSync.shared.start() }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(model)
                .environmentObject(model.store)
                .tint(Color.hzAccent)
                .onOpenURL { model.open($0) }
                .task { await model.refreshAll() }
        }
        .onChange(of: phase) { _, p in
            if p == .active { Task { await model.refreshAll() } }
        }
    }
}

extension Color {
    static let hzAccent = Color(red: 0xCC / 255, green: 0x4D / 255, blue: 0xF0 / 255)
}

struct ContentView: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var store: Store

    var body: some View {
        TabView {
            CommandsView()
                .tabItem { Label("Comandi", systemImage: "square.grid.2x2.fill") }
            ProfilesView()
                .tabItem { Label("Profili", systemImage: "rectangle.stack.fill") }
            PCsView()
                .tabItem { Label("PC", systemImage: "desktopcomputer") }
        }
        .overlay(alignment: .top) {
            if let t = model.toast {
                Label(t.text, systemImage: t.ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
                    .font(.subheadline.weight(.medium))
                    .padding(.horizontal, 16).padding(.vertical, 10)
                    .background(.regularMaterial, in: Capsule())
                    .foregroundStyle(t.ok ? Color.primary : Color.orange)
                    .padding(.top, 8)
                    .transition(.move(edge: .top).combined(with: .opacity))
            }
        }
        .animation(.spring(duration: 0.3), value: model.toast)
        .confirmationDialog(model.pendingConfirm.map { "\($0.label)?" } ?? "",
                            isPresented: Binding(get: { model.pendingConfirm != nil },
                                                 set: { if !$0 { model.pendingConfirm = nil } }),
                            titleVisibility: .visible, presenting: model.pendingConfirm) { b in
            Button(b.label, role: b.action.hasPrefix("system.") ? .destructive : nil) { Task { await model.run(b) } }
            Button("Annulla", role: .cancel) {}
        } message: { b in
            Text("Su \(store.pcs.first { $0.id == b.pcId }?.name ?? "PC")")
        }
    }
}
