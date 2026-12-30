import CoreMedia
import Foundation
import VideoToolbox

/// Mengubah H.264 Annex B menjadi gambar. Semua panggilan harus dari satu antrean.
final class VideoDecoder {
    enum Result {
        case picture(CVPixelBuffer)
        /// Tidak ada yang bisa ditampilkan sampai gambar kunci berikutnya datang.
        case needsKeyFrame(String)
        /// Tidak berisi gambar.
        case nothing
    }

    private final class Output: @unchecked Sendable {
        var picture: CVPixelBuffer?
        var status: OSStatus = noErr
    }

    private var sps = Data()
    private var pps = Data()
    private var format: CMVideoFormatDescription?
    private var session: VTDecompressionSession?
    /// Sesudah kesalahan, gambar biasa dilewati karena mengacu ke gambar yang hilang.
    private var waitingForKey = true

    deinit { closeSession() }

    func reset() {
        closeSession()
        format = nil
        sps = Data()
        pps = Data()
        waitingForKey = true
    }

    func decode(_ annexB: Data) -> Result {
        var slices = Data()
        var hasKey = false
        var newSPS: Data?
        var newPPS: Data?
        for unit in Self.units(of: annexB) {
            guard let first = unit.first else { continue }
            switch first & 0x1f {
            case 7: newSPS = Data(unit)
            case 8: newPPS = Data(unit)
            case 1, 5:
                if first & 0x1f == 5 { hasKey = true }
                var length = UInt32(unit.count).bigEndian
                slices.append(Data(bytes: &length, count: 4))
                slices.append(unit)
            default: break
            }
        }
        if let newSPS, let newPPS, newSPS != sps || newPPS != pps {
            sps = newSPS
            pps = newPPS
            closeSession()
            format = Self.makeFormat(sps: sps, pps: pps)
            waitingForKey = true
        }
        guard !slices.isEmpty else { return .nothing }
        if hasKey { waitingForKey = false }
        if waitingForKey { return .needsKeyFrame(String(localized: "an ordinary frame came before the key frame")) }
        guard let format else { return fail(String(localized: "the video description cannot be read")) }
        if session == nil { session = Self.makeSession(format) }
        guard let session else { return fail(String(localized: "the decoder could not be made")) }
        guard let sample = Self.makeSample(slices, format) else { return fail(String(localized: "the frame could not be prepared")) }

        // Tanpa bendera asinkron, penangannya selesai sebelum panggilan ini kembali.
        let output = Output()
        let sent = VTDecompressionSessionDecodeFrame(session, sampleBuffer: sample, flags: [], infoFlagsOut: nil) { status, _, image, _, _ in
            output.status = status
            output.picture = image
        }
        if sent != noErr || output.status != noErr {
            closeSession()
            return fail(String(localized: "decoding failed (\(String(sent != noErr ? sent : output.status)))"))
        }
        guard let picture = output.picture else { return .nothing }
        return .picture(picture)
    }

    private func fail(_ why: String) -> Result {
        waitingForKey = true
        return .needsKeyFrame(why)
    }

    private func closeSession() {
        if let session { VTDecompressionSessionInvalidate(session) }
        session = nil
    }

    /// Potongan di antara kode awal 00 00 01, yang juga boleh ditulis 00 00 00 01.
    static func units(of data: Data) -> [Data] {
        var found: [Data] = []
        data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) in
            let bytes = raw.bindMemory(to: UInt8.self)
            let count = bytes.count
            var start = -1
            var i = 0
            func close(at end: Int) {
                guard start >= 0 else { return }
                var last = end
                while last > start && bytes[last - 1] == 0 { last -= 1 }
                if last > start { found.append(Data(bytes[start..<last])) }
            }
            while i + 2 < count {
                if bytes[i + 2] > 1 {
                    i += 3
                } else if bytes[i] == 0 && bytes[i + 1] == 0 && bytes[i + 2] == 1 {
                    close(at: i)
                    start = i + 3
                    i += 3
                } else {
                    i += 1
                }
            }
            close(at: count)
        }
        return found
    }

    private static func makeFormat(sps: Data, pps: Data) -> CMVideoFormatDescription? {
        var format: CMVideoFormatDescription?
        sps.withUnsafeBytes { (s: UnsafeRawBufferPointer) in
            pps.withUnsafeBytes { (p: UnsafeRawBufferPointer) in
                guard let sBase = s.bindMemory(to: UInt8.self).baseAddress,
                      let pBase = p.bindMemory(to: UInt8.self).baseAddress else { return }
                let pointers = [sBase, pBase]
                let sizes = [s.count, p.count]
                CMVideoFormatDescriptionCreateFromH264ParameterSets(
                    allocator: kCFAllocatorDefault, parameterSetCount: 2,
                    parameterSetPointers: pointers, parameterSetSizes: sizes,
                    nalUnitHeaderLength: 4, formatDescriptionOut: &format)
            }
        }
        return format
    }

    private static func makeSession(_ format: CMVideoFormatDescription) -> VTDecompressionSession? {
        let wanted: [CFString: Any] = [kCVPixelBufferIOSurfacePropertiesKey: [CFString: Any]()]
        var session: VTDecompressionSession?
        let status = VTDecompressionSessionCreate(
            allocator: kCFAllocatorDefault, formatDescription: format, decoderSpecification: nil,
            imageBufferAttributes: wanted as CFDictionary, outputCallback: nil, decompressionSessionOut: &session)
        guard status == noErr, let session else { return nil }
        VTSessionSetProperty(session, key: kVTDecompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        return session
    }

    private static func makeSample(_ data: Data, _ format: CMVideoFormatDescription) -> CMSampleBuffer? {
        var block: CMBlockBuffer?
        guard CMBlockBufferCreateWithMemoryBlock(
            allocator: kCFAllocatorDefault, memoryBlock: nil, blockLength: data.count,
            blockAllocator: kCFAllocatorDefault, customBlockSource: nil, offsetToData: 0,
            dataLength: data.count, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block) == noErr,
            let block else { return nil }
        let copied = data.withUnsafeBytes { (raw: UnsafeRawBufferPointer) -> OSStatus in
            guard let base = raw.baseAddress else { return -1 }
            return CMBlockBufferReplaceDataBytes(with: base, blockBuffer: block, offsetIntoDestination: 0, dataLength: data.count)
        }
        guard copied == noErr else { return nil }
        var sample: CMSampleBuffer?
        var size = data.count
        CMSampleBufferCreateReady(
            allocator: kCFAllocatorDefault, dataBuffer: block, formatDescription: format, sampleCount: 1,
            sampleTimingEntryCount: 0, sampleTimingArray: nil, sampleSizeEntryCount: 1,
            sampleSizeArray: &size, sampleBufferOut: &sample)
        return sample
    }
}
