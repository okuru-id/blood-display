import CryptoKit
import Foundation
import Security

/// Sertifikat iPad ini: dibuat sekali, ditandatangani sendiri, dan kuncinya tinggal di Keychain.
///
/// Laptop tidak memeriksa nama atau penerbitnya, hanya sidiknya, yang dicatat saat dipasangkan.
struct PadIdentity {
    let identity: SecIdentity
    let fingerprint: Data

    struct Failure: Error {
        let step: String
        let code: Int
        var text: String { String(localized: "Wi-Fi could not be set up (\(step), code \(String(code))).") }
    }

    // load() mencari sertifikat dengan nama ini: mengubahnya membuat semua laptop harus dipasangkan ulang.
    private static let name = "Blood Display"
    private static let tag = Data("com.kurob.blooddisplay.wifi".utf8)

    static func fingerprint(_ certificate: Data) -> Data { Data(SHA256.hash(data: certificate)) }

    static func loadOrCreate() throws -> PadIdentity {
        if let found = try load() { return found }
        // Sisa percobaan yang terputus di tengah jalan.
        SecItemDelete([kSecClass: kSecClassKey, kSecAttrApplicationTag: tag] as [CFString: Any] as CFDictionary)
        SecItemDelete([kSecClass: kSecClassCertificate, kSecAttrLabel: name] as [CFString: Any] as CFDictionary)
        try create()
        guard let made = try load() else { throw Failure(step: String(localized: "identity"), code: Int(errSecItemNotFound)) }
        return made
    }

    private static func load() throws -> PadIdentity? {
        var found: CFTypeRef?
        let status = SecItemCopyMatching([
            kSecClass: kSecClassIdentity, kSecReturnRef: true, kSecMatchLimit: kSecMatchLimitAll,
        ] as [CFString: Any] as CFDictionary, &found)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess, let list = found as? NSArray else { throw Failure(step: String(localized: "reading"), code: Int(status)) }
        for item in list {
            let identity = item as! SecIdentity
            var certificate: SecCertificate?
            guard SecIdentityCopyCertificate(identity, &certificate) == errSecSuccess, let certificate,
                  SecCertificateCopySubjectSummary(certificate) as String? == name else { continue }
            return PadIdentity(identity: identity, fingerprint: fingerprint(SecCertificateCopyData(certificate) as Data))
        }
        return nil
    }

    private static func create() throws {
        var problem: Unmanaged<CFError>?
        func failure(_ step: String) -> Failure {
            Failure(step: step, code: problem.map { CFErrorGetCode($0.takeRetainedValue()) } ?? -1)
        }
        // Kuncinya tidak ikut cadangan dan tidak pindah ke perangkat lain.
        let attributes: [CFString: Any] = [
            kSecAttrKeyType: kSecAttrKeyTypeECSECPrimeRandom,
            kSecAttrKeySizeInBits: 256,
            kSecPrivateKeyAttrs: [
                kSecAttrIsPermanent: true,
                kSecAttrApplicationTag: tag,
                kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            ] as [CFString: Any],
        ]
        guard let key = SecKeyCreateRandomKey(attributes as CFDictionary, &problem) else { throw failure(String(localized: "key")) }
        guard let open = SecKeyCopyPublicKey(key), let point = SecKeyCopyExternalRepresentation(open, &problem) as Data? else {
            throw failure(String(localized: "public key"))
        }
        let body = Certificate.body(name: name, serial: Data((0..<16).map { _ in UInt8.random(in: 0...255) }), point: point)
        guard let signature = SecKeyCreateSignature(key, .ecdsaSignatureMessageX962SHA256, body as CFData, &problem) as Data? else {
            throw failure(String(localized: "signature"))
        }
        guard let certificate = SecCertificateCreateWithData(nil, Certificate.signed(body, signature) as CFData) else {
            throw Failure(step: String(localized: "certificate"), code: -1)
        }
        let status = SecItemAdd([
            kSecClass: kSecClassCertificate, kSecValueRef: certificate, kSecAttrLabel: name,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
        ] as [CFString: Any] as CFDictionary, nil)
        guard status == errSecSuccess else { throw Failure(step: String(localized: "saving"), code: Int(status)) }
    }
}

/// Sertifikat X.509 paling sederhana (RFC 5280) dalam DER. iPadOS tidak menyediakan pembuatnya.
private enum Certificate {
    private static let ecdsaWithSHA256: [UInt8] = [0x06, 0x08, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x04, 0x03, 0x02]
    private static let ecPublicKey: [UInt8] = [0x06, 0x07, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x02, 0x01]
    private static let p256: [UInt8] = [0x06, 0x08, 0x2A, 0x86, 0x48, 0xCE, 0x3D, 0x03, 0x01, 0x07]
    private static let commonName: [UInt8] = [0x06, 0x03, 0x55, 0x04, 0x03]

    static func body(name: String, serial: Data, point: Data) -> Data {
        let title = sequence(wrap(0x31, sequence(Data(commonName) + wrap(0x0C, Data(name.utf8)))))
        // Nomor seri harus positif: bit teratasnya dimatikan, dan bit berikutnya dihidupkan supaya
        // tidak ada nol di depan.
        var number = serial
        number[number.startIndex] = number[number.startIndex] & 0x7F | 0x40
        let validity = sequence(wrap(0x17, Data("260101000000Z".utf8)) + wrap(0x18, Data("20991231235959Z".utf8)))
        let key = sequence(sequence(Data(ecPublicKey) + Data(p256)) + bits(point))
        return sequence(wrap(0xA0, wrap(0x02, Data([2]))) + wrap(0x02, number) + sequence(Data(ecdsaWithSHA256))
            + title + validity + title + key)
    }

    static func signed(_ body: Data, _ signature: Data) -> Data {
        sequence(body + sequence(Data(ecdsaWithSHA256)) + bits(signature))
    }

    private static func sequence(_ content: Data) -> Data { wrap(0x30, content) }
    private static func bits(_ content: Data) -> Data { wrap(0x03, Data([0]) + content) }

    private static func wrap(_ tag: UInt8, _ content: Data) -> Data {
        var out = Data([tag])
        switch content.count {
        case ..<128: out.append(UInt8(content.count))
        case ..<256: out.append(contentsOf: [0x81, UInt8(content.count)])
        default: out.append(contentsOf: [0x82, UInt8(content.count >> 8), UInt8(content.count & 255)])
        }
        return out + content
    }
}
