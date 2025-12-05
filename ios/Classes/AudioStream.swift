import AVFoundation
import os.log

class AudioStream: NSObject {
    private let engine = AVAudioEngine()
    private let audioSession = AVAudioSession.sharedInstance()

    private let sampleRate: Double = 16000.0
    private let bufferSize: AVAudioFrameCount = 4096

    private let log = OSLog(subsystem: "com.davintech.gideon", category: "AudioStream")

    private var sendDataCallback: ((Data) -> Bool)?
    private var speakingDebounceTimer: Timer?

    // MARK: - Publishers for Flutter Event Channels
    @Published var isPeerSpeaking: Bool = false
    @Published var isMuted: Bool = false {
        didSet { os_log("Local Mic Mute set to: %{public}@", log: log, type: .info, String(isMuted)) }
    }

    // MARK: - Setup

    func initialize() throws {
        // 1. Configure Audio Session for Voice Communication
        try audioSession.setCategory(.playAndRecord, mode: .voiceCommunication, options: [.allowBluetooth, .mixWithOthers])
        try audioSession.setPreferredSampleRate(sampleRate)
        try audioSession.setActive(true)

        // 2. Setup Audio Format
        let audioFormat = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1)!

        // 3. Setup Input (Microphone)
        let inputNode = engine.inputNode
        inputNode.installTap(onBus: 0, bufferSize: bufferSize, format: audioFormat) { [weak self] buffer, time in
            guard let self = self, !self.isMuted else { return }

            // Convert AVAudioPCMBuffer to raw Data (Int16 PCM)
            let pcmBuffer = buffer.int16ChannelData![0]
            let frameLength = Int(buffer.frameLength)

            let data = Data(bytes: pcmBuffer, count: frameLength * 2) // 2 bytes per Int16 sample

            if self.sendDataCallback?(data) == false {
                os_log("Failed to send audio data.", log: self.log, type: .error)
            }
        }

        // 4. Setup Output (Speaker) - Simple player node for raw PCM
        let outputNode = AVAudioPlayerNode()
        engine.attach(outputNode)

        let mixer = engine.mainMixerNode
        engine.connect(outputNode, to: mixer, format: audioFormat)

        // 5. Start Engine
        engine.prepare()
        try engine.start()
        os_log("Audio Engine started.", log: log, type: .info)
    }

    // MARK: - Streaming Control

    func startStreaming(sendDataCallback: @escaping (Data) -> Bool, isMuted: Bool) {
        guard !engine.isRunning else { return }
        self.sendDataCallback = sendDataCallback
        self.isMuted = isMuted

        do {
            try initialize()
        } catch {
            os_log("Error starting audio streaming: %{public}@", log: log, type: .error, error.localizedDescription)
        }
    }

    func stopStreaming() {
        engine.stop()
        engine.reset()
        engine.inputNode.removeTap(onBus: 0)

        let outputNode = engine.outputNode
        outputNode.removeTap(onBus: 0)

        speakingDebounceTimer?.invalidate()
        isPeerSpeaking = false
        sendDataCallback = nil
        os_log("Audio Streaming stopped.", log: log, type: .info)
    }

    func toggleSpeakerphone() {
        do {
            let currentOutput = audioSession.currentRoute.outputs.first?.portType
            if currentOutput == .speaker {
                try audioSession.overrideOutputAudioPort(.none) // Switch back to earpiece/default
            } else {
                try audioSession.overrideOutputAudioPort(.speaker)
            }
        } catch {
            os_log("Error toggling speakerphone: %{public}@", log: log, type: .error, error.localizedDescription)
        }
    }

    // MARK: - Playback

    func play(data: Data) {
        guard let outputNode = engine.outputNode as? AVAudioPlayerNode else { return }

        let audioFormat = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: 1)!
        let frameCount = AVAudioFrameCount(data.count / 2)
        let buffer = AVAudioPCMBuffer(pcmFormat: audioFormat, frameCapacity: frameCount)!
        buffer.frameLength = frameCount

        // Copy raw bytes to buffer
        data.withUnsafeBytes { rawBuffer in
            let int16Ptr = rawBuffer.bindMemory(to: Int16.self).baseAddress!
            memcpy(buffer.int16ChannelData![0], int16Ptr, data.count)
        }

        if outputNode.isPlaying == false {
            outputNode.play()
        }
        outputNode.scheduleBuffer(buffer, at: nil)

        // Reset speaking debounce
        speakingDebounceTimer?.invalidate()
        isPeerSpeaking = true
        speakingDebounceTimer = Timer.scheduledTimer(withTimeInterval: 0.5, repeats: false) { [weak self] _ in
            self?.isPeerSpeaking = false
        }
    }
}