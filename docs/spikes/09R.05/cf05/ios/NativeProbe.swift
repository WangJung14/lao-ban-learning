import Foundation
import CryptoKit
import Security
import Darwin
// Disposable native experiment; no app integration or software fallback.
enum ProbeFailure: Error { case unavailable, keychain(OSStatus), invalid }
struct NativeProbe {
    static let process = UUID().uuidString
    static let service = "laoban.cf05.research"
    static func generate() throws -> Data {
        guard SecureEnclave.isAvailable else { throw ProbeFailure.unavailable }
        guard let access = SecAccessControlCreateWithFlags(nil,kSecAttrAccessibleWhenUnlockedThisDeviceOnly,[.privateKeyUsage],nil) else { throw ProbeFailure.invalid }
        let key = try SecureEnclave.P256.Signing.PrivateKey(accessControl:access)
        let query: [String:Any] = [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:service,kSecAttrAccount as String:"key",kSecAttrAccessible as String:kSecAttrAccessibleWhenUnlockedThisDeviceOnly,kSecValueData as String:key.dataRepresentation]
        let status=SecItemAdd(query as CFDictionary,nil)
        guard status == errSecSuccess else { throw ProbeFailure.keychain(status) }
        return key.publicKey.x963Representation // convert to standard SPKI in separate reviewed adapter
    }
    static func prove(_ message: Data) throws -> Data {
        let query: [String:Any] = [kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:service,kSecAttrAccount as String:"key",kSecReturnData as String:true,kSecMatchLimit as String:kSecMatchLimitOne]
        var item: CFTypeRef?
        let status=SecItemCopyMatching(query as CFDictionary,&item)
        guard status == errSecSuccess, let data=item as? Data else { throw ProbeFailure.keychain(status) }
        guard SecureEnclave.isAvailable else { throw ProbeFailure.unavailable }
        let key=try SecureEnclave.P256.Signing.PrivateKey(dataRepresentation:data)
        return try key.signature(for:message).derRepresentation
    }
    static func monotonicMillis() -> UInt64 {
        var info=mach_timebase_info_data_t()
        mach_timebase_info(&info)
        return UInt64(Double(mach_continuous_time())*Double(info.numer)/Double(info.denom)/1_000_000)
    }
    static func cleanup() throws {
        let query:[String:Any]=[kSecClass as String:kSecClassGenericPassword,kSecAttrService as String:service,kSecAttrAccount as String:"key"]
        let status=SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw ProbeFailure.keychain(status) }
    }
}
