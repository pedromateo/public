import UIKit
import AVFoundation
import AVKit
import ComposeApp
import VLCKitSPM

final class PlayerContainerView: UIView {
    var playerLayer: AVPlayerLayer? {
        didSet {
            oldValue?.removeFromSuperlayer()
            if let layer = playerLayer {
                layer.frame = bounds
                layer.videoGravity = .resizeAspect
                self.layer.insertSublayer(layer, at: 0)
            }
        }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        playerLayer?.frame = bounds
        for subview in subviews {
            subview.frame = bounds
        }
    }
}

final class IosHybridPlayerBackend: NSObject, IosPlaybackBackend, AVPictureInPictureControllerDelegate, VLCMediaPlayerDelegate {

    private enum Engine {
        case avPlayer
        case vlc
    }

    private let containerView: PlayerContainerView = {
        let view = PlayerContainerView()
        view.backgroundColor = .black
        return view
    }()

    private let vlcDrawableView: UIView = {
        let view = UIView()
        view.backgroundColor = .black
        view.isHidden = true
        return view
    }()

    private var activeEngine: Engine = .avPlayer
    private var avPlayer: AVPlayer?
    private var avPlayerLayer: AVPlayerLayer?
    private var pipController: AVPictureInPictureController?
    private var avTimeObserver: Any?
    private var avItemStatusObserver: NSKeyValueObservation?
    private var avTimeControlObserver: NSKeyValueObservation?
    private var avAirPlayObserver: NSKeyValueObservation?

    private var vlcPlayer: VLCMediaPlayer?

    private var onPlayingChanged: ((KotlinBoolean) -> Void)?
    private var onBufferingChanged: ((KotlinBoolean) -> Void)?
    private var onError: ((String?) -> Void)?
    private var onPositionChanged: ((KotlinLong, KotlinLong) -> Void)?
    private var onPipChanged: ((KotlinBoolean) -> Void)?
    private var onAirPlayChanged: ((KotlinBoolean) -> Void)?
    private var onTracksChanged: (([TrackOption], [TrackOption]) -> Void)?

    private var lastUrl: String = ""
    private var lastTitle: String = ""
    private var lastUserAgent: String = "IPTVisor/1.0"
    private var lastIsLive: Bool = true
    private var retryCount: Int = 0
    private let maxRetries: Int = 3
    private var retryWorkItem: DispatchWorkItem?
    private var hasFallenBackToVlc: Bool = false

    override init() {
        super.init()
        containerView.addSubview(vlcDrawableView)
        configureAudioSession()
    }

    private func configureAudioSession() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: [.allowAirPlay])
        try? session.setActive(true)
    }

    func videoContainerView() -> UIView {
        containerView
    }

    func airPlayButtonView() -> UIView {
        let picker = AVRoutePickerView()
        picker.tintColor = .white
        picker.activeTintColor = UIColor(red: 0.30, green: 0.82, blue: 0.88, alpha: 1.0)
        picker.prioritizesVideoDevices = true
        return picker
    }

    func setCallbacks(
        onPlayingChanged: @escaping (KotlinBoolean) -> Void,
        onBufferingChanged: @escaping (KotlinBoolean) -> Void,
        onError: @escaping (String?) -> Void,
        onPositionChanged: @escaping (KotlinLong, KotlinLong) -> Void,
        onPipChanged: @escaping (KotlinBoolean) -> Void,
        onAirPlayChanged: @escaping (KotlinBoolean) -> Void,
        onTracksChanged: @escaping ([TrackOption], [TrackOption]) -> Void
    ) {
        self.onPlayingChanged = onPlayingChanged
        self.onBufferingChanged = onBufferingChanged
        self.onError = onError
        self.onPositionChanged = onPositionChanged
        self.onPipChanged = onPipChanged
        self.onAirPlayChanged = onAirPlayChanged
        self.onTracksChanged = onTracksChanged
    }

    func play(url: String, title: String, userAgent: String, isLive: Bool) {
        lastUrl = url
        lastTitle = title
        lastUserAgent = userAgent.isEmpty ? "IPTVisor/1.0" : userAgent
        lastIsLive = isLive
        retryCount = 0
        hasFallenBackToVlc = false
        retryWorkItem?.cancel()

        if shouldPreferAvPlayer(url: url) {
            startAvPlayer(url: url, userAgent: lastUserAgent, isLive: isLive)
        } else {
            startVlcPlayer(url: url, userAgent: lastUserAgent)
        }
    }

    func retry() {
        guard !lastUrl.isEmpty else { return }
        play(url: lastUrl, title: lastTitle, userAgent: lastUserAgent, isLive: lastIsLive)
    }

    func togglePlayPause() {
        switch activeEngine {
        case .avPlayer:
            guard let player = avPlayer else { return }
            if player.timeControlStatus == .playing {
                player.pause()
            } else {
                player.play()
            }
        case .vlc:
            guard let player = vlcPlayer else { return }
            if player.isPlaying {
                player.pause()
                onPlayingChanged?(KotlinBoolean(bool: false))
            } else {
                player.play()
            }
        }
    }

    func seekTo(positionMs: Int64) {
        let clampedMs = max(0, positionMs)
        switch activeEngine {
        case .avPlayer:
            let time = CMTime(value: clampedMs, timescale: 1000)
            avPlayer?.seek(to: time)
        case .vlc:
            vlcPlayer?.time = VLCTime(int: Int32(clampedMs))
        }
    }

    func selectAudioTrack(trackId: String) {
        switch activeEngine {
        case .avPlayer:
            guard let item = avPlayer?.currentItem else { return }
            if let group = item.asset.mediaSelectionGroup(forMediaCharacteristic: .audible),
               let idx = Int(trackId.replacingOccurrences(of: "av_audio_", with: "")),
               idx >= 0, idx < group.options.count {
                item.select(group.options[idx], in: group)
            }
        case .vlc:
            guard let player = vlcPlayer,
                  let idx = Int32(trackId.replacingOccurrences(of: "vlc_audio_", with: "")) else { return }
            player.currentAudioTrackIndex = idx
        }
        refreshTracks()
    }

    func selectSubtitleTrack(trackId: String?) {
        switch activeEngine {
        case .avPlayer:
            guard let item = avPlayer?.currentItem,
                  let group = item.asset.mediaSelectionGroup(forMediaCharacteristic: .legible) else { return }
            if let trackId = trackId,
               let idx = Int(trackId.replacingOccurrences(of: "av_sub_", with: "")),
               idx >= 0, idx < group.options.count {
                item.select(group.options[idx], in: group)
            } else {
                item.select(nil, in: group)
            }
        case .vlc:
            guard let player = vlcPlayer else { return }
            if let trackId = trackId,
               let idx = Int32(trackId.replacingOccurrences(of: "vlc_sub_", with: "")) {
                player.currentVideoSubTitleIndex = idx
            } else {
                player.currentVideoSubTitleIndex = -1
            }
        }
        refreshTracks()
    }

    func refreshTracks() {
        var audio: [TrackOption] = []
        var subs: [TrackOption] = []

        switch activeEngine {
        case .avPlayer:
            if let item = avPlayer?.currentItem {
                if let audioGroup = item.asset.mediaSelectionGroup(forMediaCharacteristic: .audible) {
                    let selected = item.currentMediaSelection.selectedMediaOption(in: audioGroup)
                    for (idx, opt) in audioGroup.options.enumerated() {
                        audio.append(TrackOption(
                            id: "av_audio_\(idx)",
                            label: opt.displayName,
                            isSelected: opt == selected,
                            groupIndex: Int32(idx),
                            trackIndex: 0
                        ))
                    }
                }
                if let subGroup = item.asset.mediaSelectionGroup(forMediaCharacteristic: .legible) {
                    let selected = item.currentMediaSelection.selectedMediaOption(in: subGroup)
                    for (idx, opt) in subGroup.options.enumerated() {
                        subs.append(TrackOption(
                            id: "av_sub_\(idx)",
                            label: opt.displayName,
                            isSelected: opt == selected,
                            groupIndex: Int32(idx),
                            trackIndex: 0
                        ))
                    }
                }
            }
        case .vlc:
            if let player = vlcPlayer {
                let currentAudio = player.currentAudioTrackIndex
                if let names = player.audioTrackNames as? [String],
                   let indexes = player.audioTrackIndexes as? [NSNumber] {
                    for (name, num) in zip(names, indexes) {
                        let idx = num.int32Value
                        if idx >= 0 {
                            audio.append(TrackOption(
                                id: "vlc_audio_\(idx)",
                                label: name,
                                isSelected: idx == currentAudio,
                                groupIndex: idx,
                                trackIndex: 0
                            ))
                        }
                    }
                }
                let currentSub = player.currentVideoSubTitleIndex
                if let names = player.videoSubTitlesNames as? [String],
                   let indexes = player.videoSubTitlesIndexes as? [NSNumber] {
                    for (name, num) in zip(names, indexes) {
                        let idx = num.int32Value
                        if idx >= 0 {
                            subs.append(TrackOption(
                                id: "vlc_sub_\(idx)",
                                label: name,
                                isSelected: idx == currentSub,
                                groupIndex: idx,
                                trackIndex: 0
                            ))
                        }
                    }
                }
            }
        }

        onTracksChanged?(audio, subs)
    }

    func canEnterPip() -> Bool {
        activeEngine == .avPlayer && AVPictureInPictureController.isPictureInPictureSupported()
    }

    func enterPip() {
        guard activeEngine == .avPlayer, let pip = pipController, pip.isPictureInPicturePossible else { return }
        pip.startPictureInPicture()
    }

    func stop() {
        retryWorkItem?.cancel()
        teardownAvPlayer()
        teardownVlcPlayer()
        onPlayingChanged?(KotlinBoolean(bool: false))
        onBufferingChanged?(KotlinBoolean(bool: false))
    }

    func releasePlayer() {
        stop()
    }

    // MARK: - Engine Selection

    private func shouldPreferAvPlayer(url: String) -> Bool {
        let clean = url.components(separatedBy: "?").first?.lowercased() ?? url.lowercased()
        return clean.hasSuffix(".m3u8") || clean.hasSuffix(".mp4") || clean.hasSuffix(".mov") || clean.hasSuffix(".m4v")
    }

    // MARK: - AVPlayer

    private func startAvPlayer(url: String, userAgent: String, isLive: Bool) {
        teardownVlcPlayer()
        teardownAvPlayer()
        activeEngine = .avPlayer
        vlcDrawableView.isHidden = true

        guard let nsUrl = URL(string: url) else {
            onError?("URL de reproducción inválida.")
            onBufferingChanged?(KotlinBoolean(bool: false))
            return
        }

        let headers = ["User-Agent": userAgent]
        let asset = AVURLAsset(url: nsUrl, options: ["AVURLAssetHTTPHeaderFieldsKey": headers])
        let item = AVPlayerItem(asset: asset)
        let player = AVPlayer(playerItem: item)
        player.allowsExternalPlayback = true

        let layer = AVPlayerLayer(player: player)
        containerView.playerLayer = layer
        avPlayerLayer = layer
        avPlayer = player

        if AVPictureInPictureController.isPictureInPictureSupported() {
            let pip = AVPictureInPictureController(playerLayer: layer)
            pip?.delegate = self
            pipController = pip
        }

        avItemStatusObserver = item.observe(\.status, options: [.new]) { [weak self] observedItem, _ in
            DispatchQueue.main.async {
                guard let self = self else { return }
                switch observedItem.status {
                case .readyToPlay:
                    self.retryCount = 0
                    self.onError?(nil)
                    self.onBufferingChanged?(KotlinBoolean(bool: false))
                    self.refreshTracks()
                case .failed:
                    if !self.hasFallenBackToVlc {
                        self.hasFallenBackToVlc = true
                        self.startVlcPlayer(url: url, userAgent: userAgent)
                    } else {
                        self.handlePlaybackFailure(message: observedItem.error?.localizedDescription ?? "Error de reproducción")
                    }
                default:
                    break
                }
            }
        }

        avTimeControlObserver = player.observe(\.timeControlStatus, options: [.new]) { [weak self] observedPlayer, _ in
            DispatchQueue.main.async {
                guard let self = self else { return }
                switch observedPlayer.timeControlStatus {
                case .playing:
                    self.onPlayingChanged?(KotlinBoolean(bool: true))
                    self.onBufferingChanged?(KotlinBoolean(bool: false))
                case .waitingToPlayAtSpecifiedRate:
                    self.onBufferingChanged?(KotlinBoolean(bool: true))
                case .paused:
                    self.onPlayingChanged?(KotlinBoolean(bool: false))
                    self.onBufferingChanged?(KotlinBoolean(bool: false))
                @unknown default:
                    break
                }
            }
        }

        avAirPlayObserver = player.observe(\.isExternalPlaybackActive, options: [.new]) { [weak self] observedPlayer, _ in
            DispatchQueue.main.async {
                self?.onAirPlayChanged?(KotlinBoolean(bool: observedPlayer.isExternalPlaybackActive))
            }
        }

        if !isLive {
            let interval = CMTime(seconds: 0.5, preferredTimescale: CMTimeScale(NSEC_PER_SEC))
            avTimeObserver = player.addPeriodicTimeObserver(forInterval: interval, queue: .main) { [weak self] time in
                guard let self = self, let duration = player.currentItem?.duration else { return }
                let posMs = Int64(max(0.0, CMTimeGetSeconds(time)) * 1000.0)
                let durSeconds = CMTimeGetSeconds(duration)
                let durMs = durSeconds.isFinite && durSeconds > 0 ? Int64(durSeconds * 1000.0) : 0
                self.onPositionChanged?(KotlinLong(value: posMs), KotlinLong(value: durMs))
            }
        }

        player.play()
    }

    private func teardownAvPlayer() {
        if let observer = avTimeObserver {
            avPlayer?.removeTimeObserver(observer)
            avTimeObserver = nil
        }
        avItemStatusObserver?.invalidate()
        avItemStatusObserver = nil
        avTimeControlObserver?.invalidate()
        avTimeControlObserver = nil
        avAirPlayObserver?.invalidate()
        avAirPlayObserver = nil
        pipController?.delegate = nil
        pipController = nil
        avPlayer?.pause()
        avPlayer = nil
        containerView.playerLayer = nil
        avPlayerLayer = nil
    }

    // MARK: - MobileVLCKit

    private func startVlcPlayer(url: String, userAgent: String) {
        teardownAvPlayer()
        teardownVlcPlayer()
        activeEngine = .vlc
        vlcDrawableView.isHidden = false
        onAirPlayChanged?(KotlinBoolean(bool: false))

        guard let nsUrl = URL(string: url) else {
            onError?("URL de reproducción inválida.")
            onBufferingChanged?(KotlinBoolean(bool: false))
            return
        }

        let media = VLCMedia(url: nsUrl)
        media.addOptions([
            "http-user-agent": userAgent,
            "network-caching": 1500
        ])

        let player = VLCMediaPlayer()
        player.drawable = vlcDrawableView
        player.delegate = self
        player.media = media
        vlcPlayer = player
        player.play()
    }

    private func teardownVlcPlayer() {
        vlcPlayer?.stop()
        vlcPlayer?.delegate = nil
        vlcPlayer?.drawable = nil
        vlcPlayer = nil
        vlcDrawableView.isHidden = true
    }

    func mediaPlayerStateChanged(_ aNotification: Notification) {
        guard let player = vlcPlayer else { return }
        DispatchQueue.main.async {
            switch player.state {
            case .opening, .buffering:
                self.onBufferingChanged?(KotlinBoolean(bool: true))
            case .playing:
                self.retryCount = 0
                self.onError?(nil)
                self.onBufferingChanged?(KotlinBoolean(bool: false))
                self.onPlayingChanged?(KotlinBoolean(bool: true))
                self.refreshTracks()
            case .paused, .stopped:
                self.onBufferingChanged?(KotlinBoolean(bool: false))
                self.onPlayingChanged?(KotlinBoolean(bool: false))
            case .error:
                self.handlePlaybackFailure(message: "Error al reproducir el stream.")
            default:
                break
            }
        }
    }

    func mediaPlayerTimeChanged(_ aNotification: Notification) {
        guard let player = vlcPlayer, !lastIsLive else { return }
        let posMs = Int64(max(0, player.time.intValue))
        let durMs = Int64(max(0, player.media?.length.intValue ?? 0))
        DispatchQueue.main.async {
            self.onPositionChanged?(KotlinLong(value: posMs), KotlinLong(value: durMs))
        }
    }

    // MARK: - Retries

    private func handlePlaybackFailure(message: String) {
        if retryCount < maxRetries {
            retryCount += 1
            let delaySeconds = 1.5 * Double(retryCount)
            retryWorkItem?.cancel()
            let work = DispatchWorkItem { [weak self] in
                guard let self = self else { return }
                if self.activeEngine == .avPlayer {
                    self.startAvPlayer(url: self.lastUrl, userAgent: self.lastUserAgent, isLive: self.lastIsLive)
                } else {
                    self.startVlcPlayer(url: self.lastUrl, userAgent: self.lastUserAgent)
                }
            }
            retryWorkItem = work
            DispatchQueue.main.asyncAfter(deadline: .now() + delaySeconds, execute: work)
        } else {
            onBufferingChanged?(KotlinBoolean(bool: false))
            onPlayingChanged?(KotlinBoolean(bool: false))
            onError?(message)
        }
    }

    // MARK: - AVPictureInPictureControllerDelegate

    func pictureInPictureControllerDidStartPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        onPipChanged?(KotlinBoolean(bool: true))
    }

    func pictureInPictureControllerDidStopPictureInPicture(_ pictureInPictureController: AVPictureInPictureController) {
        onPipChanged?(KotlinBoolean(bool: false))
    }
}
