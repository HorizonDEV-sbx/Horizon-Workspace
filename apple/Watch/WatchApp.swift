/*
 * Horizon Workspace per Apple Watch: le azioni del profilo attivo, cambio profilo e PC.
 * I dati (PC e chiavi) arrivano dall'iPhone con WatchConnectivity. L'orologio prova a parlare con il PC
 * da solo (Wi-Fi o tramite l'iPhone, oppure Horizon Account); se non ci riesce, chiede all'iPhone.
 */
import SwiftUI
import WatchConnectivity
import WidgetKit

let hzAccent = Color(red: 0xCC / 255, green: 0x4D / 255, blue: 0xF0 / 255)

@main
struct HorizonWorkspaceWatchApp: App {
    @StateObject private var model = WatchModel()

    var body: some Scene {
        WindowGroup {
            WatchHome()
                .environmentObject(model)
                .environmentObject(model.store)
                .tint(hzAccent)
                .onOpenURL { model.open($0) }
        }
    }
}

@MainActor
final class WatchModel: NSObject, ObservableObject, WCSessionDelegate {
    let store = Store.shared
    @Published var busy: String?
    @Published var message: LastResult?
    @Published var confirm: WidgetButton?

    override init() {
        super.init()
        if WCSession.isSupported() {
            WCSession.default.delegate = self
            WCSession.default.activate()
        }
    }

    func run(_ b: WidgetButton) async {
        busy = b.id
        defer { busy = nil }
        var r = await Actions.run(pcId: b.pcId, action: b.action)
        if !r.ok, let viaPhone = await askPhone(["pc": b.pcId, "run": b.action]) { r = viaPhone }
        store.reload()
        show(r)
        WidgetCenter.shared.reloadAllTimelines()
    }

    func setProfile(_ pc: String, _ profile: String) async {
        var r = await Actions.setProfile(pcId: pc, profile: profile)
        if !r.ok, let viaPhone = await askPhone(["pc": pc, "profile": profile]) {
            r = viaPhone
            if r.ok { store.update(pc: pc) { $0.catalog?.active_profile = profile } }
        }
        store.reload()
        WidgetCenter.shared.reloadAllTimelines()
        if !r.ok { show(r) }
    }

    func refresh() async {
        guard let pc = store.selected else { return }
        if let (cat, _) = try? await PCClient.catalog(pc, account: store.account) {
            store.update(pc: pc.id) { $0.catalog = cat }
        } else {
            _ = await askPhone(["sync": true])
        }
    }

    func show(_ r: LastResult) {
        message = r
        let t = r.date
        Task {
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if message?.date == t { message = nil }
        }
    }

    /// Chiede all'iPhone (se raggiungibile) di eseguire. nil se l'iPhone non risponde.
    private func askPhone(_ msg: [String: Any]) async -> LastResult? {
        guard WCSession.default.activationState == .activated, WCSession.default.isReachable else { return nil }
        return await withCheckedContinuation { cont in
            WCSession.default.sendMessage(msg, replyHandler: { reply in
                cont.resume(returning: LastResult(text: reply["text"] as? String ?? "Fatto", ok: reply["ok"] as? Bool ?? true, date: Date()))
            }, errorHandler: { _ in cont.resume(returning: nil) })
        }
    }

    func open(_ url: URL) {
        guard url.scheme == HZ.urlScheme,
              let q = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems else { return }
        let v = { (n: String) in q.first { $0.name == n }?.value }
        guard let pcId = v("pc"), let pc = store.pcs.first(where: { $0.id == pcId }) else { return }
        store.select(pcId)
        if url.host == "run", let a = v("action"), let info = pc.action(a) {
            let b = WidgetButton(pcId: pcId, action: a, label: info.label, symbol: info.symbol, confirm: info.confirm)
            if b.confirm { confirm = b } else { Task { await run(b) } }
        } else if url.host == "profile", let p = v("profile") {
            Task { await setProfile(pcId, p) }
        }
    }

    // MARK: WCSessionDelegate

    nonisolated func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        let ctx = session.receivedApplicationContext
        Task { @MainActor in
            self.apply(ctx)
            await self.syncIfEmpty()
        }
    }

    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        Task { @MainActor in await self.syncIfEmpty() }
    }

    /// Prima apertura (o dati persi): chiediamo all'iPhone di mandarci PC e chiavi.
    private func syncIfEmpty() async {
        if store.pcs.isEmpty { _ = await askPhone(["sync": true]) }
    }

    nonisolated func session(_ session: WCSession, didReceiveApplicationContext ctx: [String: Any]) {
        Task { @MainActor in self.apply(ctx) }
    }

    private func apply(_ ctx: [String: Any]) {
        guard let data = ctx["store"] as? Data else { return }
        let dec = JSONDecoder()
        dec.dateDecodingStrategy = .secondsSince1970
        guard var d = try? dec.decode(StoreData.self, from: data) else { return }
        d.last = store.data.last
        // i dati dell'iPhone possono essere più vecchi di quelli dell'orologio (es. profilo cambiato da qui):
        // per ogni PC teniamo il catalogo con la revisione più alta
        for i in d.pcs.indices {
            if let mine = store.data.pcs.first(where: { $0.id == d.pcs[i].id }),
               (mine.catalog?.revision ?? 0) > (d.pcs[i].catalog?.revision ?? 0) {
                d.pcs[i].catalog = mine.catalog
                d.pcs[i].status = mine.status
                d.pcs[i].updated = mine.updated
            }
        }
        if let sel = store.data.selectedPC, d.pcs.contains(where: { $0.id == sel }) { d.selectedPC = sel }
        store.replace(d)
        // le complicazioni propongono le azioni del catalogo: watchOS le legge una volta e le tiene,
        // quindi quando arrivano dati nuovi gli chiediamo di rileggerle
        WidgetCenter.shared.invalidateConfigurationRecommendations()
        WidgetCenter.shared.reloadAllTimelines()
    }
}

enum WatchRoute: Hashable { case profiles, pcs }

struct WatchHome: View {
    @EnvironmentObject var model: WatchModel
    @EnvironmentObject var store: Store
    @State private var path: [WatchRoute] = []

    var body: some View {
        NavigationStack(path: $path) {
            if let pc = store.selected {
                ScrollView {
                    VStack(spacing: 8) {
                        if let prof = pc.activeProfile {
                            NavigationLink(value: WatchRoute.profiles) {
                                Label(prof.name, systemImage: prof.symbol ?? "square.grid.2x2.fill")
                                    .frame(maxWidth: .infinity)
                            }
                            LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                                ForEach(prof.items, id: \.action) { it in
                                    let d = pc.display(it)
                                    let b = WidgetButton(pcId: pc.id, action: it.action, label: d.label, symbol: d.symbol, confirm: d.confirm)
                                    Button {
                                        if b.confirm { model.confirm = b } else { Task { await model.run(b) } }
                                    } label: {
                                        VStack(spacing: 3) {
                                            if model.busy == b.id { ProgressView() } else { Image(systemName: b.symbol).font(.title3) }
                                            Text(b.label).font(.system(size: 11, weight: .medium)).lineLimit(1).minimumScaleFactor(0.7)
                                        }
                                        .frame(maxWidth: .infinity, minHeight: 56)
                                    }
                                    .tint(b.confirm ? .red : hzAccent)
                                }
                            }
                        } else {
                            Text("Nessun profilo su questo PC").foregroundStyle(.secondary)
                        }
                        if store.pcs.count > 1 {
                            NavigationLink(value: WatchRoute.pcs) { Label("Cambia PC", systemImage: "desktopcomputer") }
                        }
                    }
                }
                .navigationTitle(pc.name)
                .navigationDestination(for: WatchRoute.self) { r in
                    switch r {
                    case .profiles: ProfilePicker(pcId: pc.id)
                    case .pcs: PCPicker()
                    }
                }
                .overlay(alignment: .bottom) {
                    if let m = model.message {
                        Text(m.text).font(.footnote).padding(8).frame(maxWidth: .infinity)
                            .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 10))
                            .foregroundStyle(m.ok ? Color.primary : Color.orange)
                    }
                }
                .task { await model.refresh() }
            } else {
                VStack(spacing: 8) {
                    Image(systemName: "iphone").font(.title).foregroundStyle(hzAccent)
                    Text("Apri Horizon Workspace sull'iPhone e aggiungi un PC").font(.footnote).multilineTextAlignment(.center)
                }
            }
        }
        .confirmationDialog(model.confirm.map { "\($0.label)?" } ?? "",
                            isPresented: Binding(get: { model.confirm != nil }, set: { if !$0 { model.confirm = nil } }),
                            presenting: model.confirm) { b in
            Button(b.label, role: .destructive) { Task { await model.run(b) } }
            Button("Annulla", role: .cancel) {}
        }
    }
}

struct ProfilePicker: View {
    @EnvironmentObject var model: WatchModel
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss
    let pcId: String

    var body: some View {
        let pc = store.pcs.first { $0.id == pcId }
        List(pc?.catalog?.profiles ?? []) { p in
            Button {
                // prima si torna indietro, poi si cambia profilo: cambiare la pagina sotto mentre
                // si chiude questa lasciava l'orologio con il titolo sbagliato
                dismiss()
                Task {
                    try? await Task.sleep(nanoseconds: 400_000_000)
                    await model.setProfile(pcId, p.id)
                }
            } label: {
                Label(p.name, systemImage: p.id == pc?.activeProfile?.id ? "checkmark.circle.fill" : (p.symbol ?? "circle"))
            }
        }
        .navigationTitle("Profili")
    }
}

struct PCPicker: View {
    @EnvironmentObject var store: Store
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        List(store.pcs) { pc in
            Button { store.select(pc.id); dismiss() } label: {
                Label(pc.name, systemImage: pc.id == store.selected?.id ? "checkmark.circle.fill" : "desktopcomputer")
            }
        }
        .navigationTitle("PC")
    }
}
