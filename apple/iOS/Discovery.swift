/*
 * Ricerca dei PC con Horizon Workspace nella rete locale. L'agente del PC risponde a "HZW?" sulla
 * porta UDP 47811 con {"app":"horizon-workspace","id":…,"name":…,"port":…}.
 * iOS non permette il broadcast senza un permesso speciale di Apple, quindi chiediamo a ogni indirizzo
 * della rete locale (al massimo un /24 per interfaccia), come fa Horizon Kinect.
 */
import Foundation

struct FoundPC: Identifiable, Hashable {
    let addr: String
    let id: String
    let name: String
    let port: Int
}

@MainActor
final class Discovery: ObservableObject {
    @Published private(set) var found: [FoundPC] = []
    @Published private(set) var searching = false

    private var task: Task<Void, Never>?

    func start(seconds: Double = 4) {
        task?.cancel()
        found = []
        searching = true
        task = Task { [weak self] in
            let res = await Task.detached(priority: .userInitiated) { Discovery.scan(seconds: seconds) }.value
            self?.found = res
            self?.searching = false
        }
    }

    nonisolated private static func scan(seconds: Double) -> [FoundPC] {
        let s = socket(AF_INET, SOCK_DGRAM, Int32(IPPROTO_UDP))
        guard s >= 0 else { return [] }
        defer { close(s) }
        var local = sockaddr_in()
        local.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        local.sin_family = sa_family_t(AF_INET)
        local.sin_addr.s_addr = INADDR_ANY
        withUnsafePointer(to: &local) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { _ = bind(s, $0, socklen_t(MemoryLayout<sockaddr_in>.size)) }
        }
        _ = fcntl(s, F_SETFL, fcntl(s, F_GETFL) | O_NONBLOCK)

        var targets = Set<UInt32>()
        #if targetEnvironment(simulator)
        targets.insert(0x7F00_0001)   // nel simulatore anche il Mac stesso (agente di prova)
        #endif
        for (addr, mask) in interfaces() {
            let prefixMask = max(mask, 0xFFFF_FF00)   // al massimo 254 indirizzi
            let net = addr & prefixMask
            let count = ~prefixMask
            if count < 2 { continue }
            for h in 1..<count where net | h != addr { targets.insert(net | h) }
        }
        let msg = Array("HZW?".utf8)
        var results: [String: FoundPC] = [:]
        var buf = [UInt8](repeating: 0, count: 1024)
        let end = Date().addingTimeInterval(seconds)
        var round = 0
        while Date() < end {
            if round < 2 {   // due giri di domande, per i pacchetti persi
                for t in targets {
                    var to = sockaddr_in()
                    to.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
                    to.sin_family = sa_family_t(AF_INET)
                    to.sin_port = HZ.discoveryPort.bigEndian
                    to.sin_addr.s_addr = t.bigEndian
                    withUnsafePointer(to: &to) {
                        $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                            _ = sendto(s, msg, msg.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
                        }
                    }
                }
                round += 1
            }
            let until = Date().addingTimeInterval(round < 2 ? 1.2 : 0.2)
            while Date() < until {
                var from = sockaddr_in()
                var len = socklen_t(MemoryLayout<sockaddr_in>.size)
                let n = withUnsafeMutablePointer(to: &from) {
                    $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { recvfrom(s, &buf, buf.count, 0, $0, &len) }
                }
                if n <= 0 { usleep(20_000); continue }
                guard let o = (try? JSONSerialization.jsonObject(with: Data(buf[0..<n]))) as? [String: Any],
                      o["app"] as? String == "horizon-workspace", let id = o["id"] as? String else { continue }
                var a = from.sin_addr
                var str = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
                inet_ntop(AF_INET, &a, &str, socklen_t(INET_ADDRSTRLEN))
                let addr = String(cString: str)
                if results[id] == nil || addr != "127.0.0.1" {
                    results[id] = FoundPC(addr: addr, id: id, name: o["name"] as? String ?? addr,
                                          port: o["port"] as? Int ?? HZ.defaultPort)
                }
            }
        }
        return results.values.sorted { $0.name < $1.name }
    }

    /// Indirizzi IPv4 e maschere delle interfacce attive (Wi-Fi, Ethernet), in ordine di host.
    nonisolated private static func interfaces() -> [(UInt32, UInt32)] {
        var out: [(UInt32, UInt32)] = []
        var ifap: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifap) == 0, let first = ifap else { return out }
        defer { freeifaddrs(ifap) }
        var p: UnsafeMutablePointer<ifaddrs>? = first
        while let i = p {
            defer { p = i.pointee.ifa_next }
            let flags = Int32(i.pointee.ifa_flags)
            guard flags & IFF_UP != 0, flags & IFF_LOOPBACK == 0, let sa = i.pointee.ifa_addr,
                  sa.pointee.sa_family == UInt8(AF_INET), let nm = i.pointee.ifa_netmask else { continue }
            let name = String(cString: i.pointee.ifa_name)
            guard name.hasPrefix("en") || name.hasPrefix("bridge") else { continue }
            let addr = sa.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
            let mask = nm.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
            out.append((addr, mask))
        }
        return out
    }
}
