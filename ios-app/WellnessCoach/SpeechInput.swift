import AVFoundation
import Foundation
import Speech

@MainActor
final class SpeechInput: NSObject, AVSpeechSynthesizerDelegate {
    private let engine = AVAudioEngine()
    private let synthesizer = AVSpeechSynthesizer()
    private var request: SFSpeechAudioBufferRecognitionRequest?
    private var task: SFSpeechRecognitionTask?
    private var continuation: CheckedContinuation<String, Error>?
    private var deadline: Task<Void, Never>?
    private var partial = ""
    private var preparing = false
    private var generation = UUID()

    private var silenceTimer: Task<Void, Never>?
    private var speechID: ObjectIdentifier?
    private var spoken: CheckedContinuation<Void, Never>?

    override init() { super.init(); synthesizer.delegate = self }

    func listen(automaticEnd: Bool = false) async throws -> String {
        guard continuation == nil, !preparing else { throw MindError("녹음을 준비하고 있어요.") }
        preparing = true
        defer { preparing = false }
        let id = UUID()
        generation = id
        let access = await withCheckedContinuation { callback in
            SFSpeechRecognizer.requestAuthorization { callback.resume(returning: $0) }
        }
        let mic = await withCheckedContinuation { callback in
            AVAudioSession.sharedInstance().requestRecordPermission { callback.resume(returning: $0) }
        }
        guard id == generation else { return "" }
        guard access == .authorized, mic, let recognizer = SFSpeechRecognizer(locale: Locale(identifier: "ko-KR")),
              recognizer.isAvailable, recognizer.supportsOnDeviceRecognition else {
            throw MindError("기기 내 한국어 음성 인식과 마이크 권한이 필요해요. 직접 입력도 가능해요.")
        }
        silence()
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .measurement)
        try session.setActive(true)
        let input = engine.inputNode
        let format = input.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            try? session.setActive(false)
            throw MindError("마이크를 사용할 수 없어요.")
        }
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.requiresOnDeviceRecognition = true
        req.shouldReportPartialResults = true
        request = req
        partial = ""
        input.installTap(onBus: 0, bufferSize: 1024, format: format) { buffer, _ in req.append(buffer) }
        engine.prepare()
        do { try engine.start() } catch { clean(); throw error }
        return try await withCheckedThrowingContinuation { reply in
            continuation = reply
            task = recognizer.recognitionTask(with: req) { [weak self] result, error in
                Task { @MainActor in
                    guard let self, self.generation == id, self.continuation != nil else { return }
                    if let transcription = result?.bestTranscription.formattedString, transcription != self.partial {
                        self.partial = transcription
                        if automaticEnd && !transcription.isEmpty {
                            self.silenceTimer?.cancel()
                            self.silenceTimer = Task { [weak self] in
                                try? await Task.sleep(nanoseconds: 1_400_000_000)
                                if !Task.isCancelled && self?.generation == id { self?.stop(cancel: false) }
                            }
                        }
                    }
                    if result?.isFinal == true { self.finish(.success(self.partial)) }
                    else if error != nil { self.finish(self.partial.isEmpty ? .failure(MindError("음성을 인식하지 못했어요.")) : .success(self.partial)) }
                }
            }
            deadline = Task { [weak self] in
                try? await Task.sleep(nanoseconds: 60_000_000_000)
                if !Task.isCancelled { self?.stop(cancel: false) }
            }
        }
    }
    func stop(cancel: Bool) {
        if cancel { generation = UUID() }
        guard continuation != nil else { return }
        if cancel { finish(.success("")); return }
        request?.endAudio()
        deadline?.cancel()
        deadline = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            if !Task.isCancelled, let self { self.finish(.success(self.partial)) }
        }
    }
    private func finish(_ result: Result<String, Error>) {
        let receiver = continuation; continuation = nil
        clean()
        receiver?.resume(with: result)
    }
    private func clean() {
        silenceTimer?.cancel(); silenceTimer = nil
        deadline?.cancel(); deadline = nil
        engine.stop(); engine.inputNode.removeTap(onBus: 0)
        task?.cancel(); task = nil; request = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
    }
    private func utterance(_ text: String) -> AVSpeechUtterance {
        let line = AVSpeechUtterance(string: text)
        line.voice = AVSpeechSynthesisVoice(language: "ko-KR")
        return line
    }
    func speak(_ text: String) {
        silence()
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        synthesizer.speak(utterance(text))
    }
    func speakAndWait(_ text: String) async throws {
        silence()
        try AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio)
        let line = utterance(text)
        speechID = ObjectIdentifier(line)
        await withCheckedContinuation { reply in
            spoken = reply
            synthesizer.speak(line)
        }
    }
    private func finished(_ id: ObjectIdentifier?) {
        guard id == speechID else { return }
        speechID = nil
        let reply = spoken; spoken = nil; reply?.resume()
    }
    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didFinish utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor in finished(id) }
    }
    nonisolated func speechSynthesizer(_ synthesizer: AVSpeechSynthesizer, didCancel utterance: AVSpeechUtterance) {
        let id = ObjectIdentifier(utterance)
        Task { @MainActor in finished(id) }
    }
    func silence() { finished(speechID); synthesizer.stopSpeaking(at: .immediate) }
}
