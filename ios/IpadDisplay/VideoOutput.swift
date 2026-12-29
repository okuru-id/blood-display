import AVFoundation
import CoreMedia

/// Menampilkan gambar yang sudah didekode, secepatnya, lewat lapisan video bawaan iPadOS.
/// `show` boleh dipanggil di luar antrean utama; itulah gunanya perender dipisah dari lapisannya.
final class VideoOutput {
    let layer = AVSampleBufferDisplayLayer()
    private let renderer: AVSampleBufferVideoRenderer
    private var format: CMVideoFormatDescription?

    init() {
        renderer = layer.sampleBufferRenderer
        layer.videoGravity = .resizeAspect
    }

    /// Selalu dari antrean dekode.
    func show(_ picture: CVPixelBuffer) {
        if renderer.status == .failed || renderer.requiresFlushToResumeDecoding { renderer.flush() }
        if format.map({ !CMVideoFormatDescriptionMatchesImageBuffer($0, imageBuffer: picture) }) ?? true {
            format = nil
            CMVideoFormatDescriptionCreateForImageBuffer(
                allocator: kCFAllocatorDefault, imageBuffer: picture, formatDescriptionOut: &format)
        }
        guard let format else { return }
        var timing = CMSampleTimingInfo(
            duration: .invalid, presentationTimeStamp: CMClockGetTime(CMClockGetHostTimeClock()), decodeTimeStamp: .invalid)
        var sample: CMSampleBuffer?
        CMSampleBufferCreateReadyWithImageBuffer(
            allocator: kCFAllocatorDefault, imageBuffer: picture, formatDescription: format,
            sampleTiming: &timing, sampleBufferOut: &sample)
        guard let sample else { return }
        if let list = CMSampleBufferGetSampleAttachmentsArray(sample, createIfNecessary: true), CFArrayGetCount(list) > 0 {
            let first = unsafeBitCast(CFArrayGetValueAtIndex(list, 0), to: CFMutableDictionary.self)
            CFDictionarySetValue(
                first,
                Unmanaged.passUnretained(kCMSampleAttachmentKey_DisplayImmediately).toOpaque(),
                Unmanaged.passUnretained(kCFBooleanTrue).toOpaque())
        }
        renderer.enqueue(sample)
    }

    /// Menghapus gambar terakhir, supaya layar laptop tidak tertinggal di iPad.
    func clear() {
        renderer.flush(removingDisplayedImage: true, completionHandler: nil)
    }
}
