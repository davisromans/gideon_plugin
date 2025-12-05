package com.davintech.gideon_p2p_plugin

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.util.Log
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.io.OutputStream

class AudioStreamManager(
    private val context: Context,
    private val coroutineScope: CoroutineScope,
    private val onStreamError: () -> Unit,
) {
    companion object {
        private const val TAG = "AudioStreamManager"
        private const val SAMPLE_RATE = 16000
        private const val CHANNEL_CONFIG_IN = AudioFormat.CHANNEL_IN_MONO
        private const val CHANNEL_CONFIG_OUT = AudioFormat.CHANNEL_OUT_MONO
        private const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
    }

    private val minInputBufferSize = AudioRecord.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG_IN, AUDIO_FORMAT) * 4
    private val minOutputBufferSize = AudioTrack.getMinBufferSize(SAMPLE_RATE, CHANNEL_CONFIG_OUT, AUDIO_FORMAT) * 4

    private var audioRecorder: AudioRecord? = null
    private var audioPlayer: AudioTrack? = null
    private var audioManager: AudioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private var sendJob: Job? = null
    private var receiveJob: Job? = null
    private var speakingDebounceJob: Job? = null

    val isPeerActivelySpeaking = MutableStateFlow(false)
    val isRecordingActive = MutableStateFlow(false)

    @SuppressLint("MissingPermission")
    fun initialize() {
        Log.d(TAG, "Initializing Audio Stack...")
        cleanup()
        audioRecorder = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE, CHANNEL_CONFIG_IN, AUDIO_FORMAT, minInputBufferSize)
        audioPlayer = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AUDIO_FORMAT).setSampleRate(SAMPLE_RATE).setChannelMask(CHANNEL_CONFIG_OUT).build())
            .setBufferSizeInBytes(minOutputBufferSize).setTransferMode(AudioTrack.MODE_STREAM).build()
        Log.d(TAG, "Audio Stack Initialized. Recorder state: ${audioRecorder?.state}, Player state: ${audioPlayer?.state}")
    }

    fun startStreaming(inputStream: InputStream, outputStream: OutputStream, isMutedFlow: StateFlow<Boolean>) {
        if (sendJob?.isActive == true) return
        if (audioRecorder?.state != AudioRecord.STATE_INITIALIZED || audioPlayer?.state != AudioTrack.STATE_INITIALIZED) {
            Log.e(TAG, "Cannot start streaming, audio stack not initialized.")
            return
        }
        setSpeakerphoneOn(true)
        sendJob = createSendJob(outputStream, isMutedFlow)
        receiveJob = createReceiveJob(inputStream)
    }

    fun stopStreaming() {
        sendJob?.cancel()
        receiveJob?.cancel()
        speakingDebounceJob?.cancel()
        isRecordingActive.value = false
        coroutineScope.launch {
            try {
                if (audioPlayer?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    audioPlayer?.pause()
                    audioPlayer?.flush()
                }
            } catch (e: Exception) { Log.e(TAG, "Error stopping audio player", e) }
        }
        setSpeakerphoneOn(false)
    }

    @SuppressLint("MissingPermission")
    private fun createSendJob(outputStream: OutputStream, isMutedFlow: StateFlow<Boolean>) = coroutineScope.launch(Dispatchers.IO) {
        try {
            delay(250)
            audioRecorder?.startRecording()
            isRecordingActive.value = true
            val buffer = ByteArray(minInputBufferSize)

            while (currentCoroutineContext().isActive) {
                val bytesRead = audioRecorder?.read(buffer, 0, buffer.size) ?: -1
                if (bytesRead > 0 && !isMutedFlow.value) {
                    try {
                        outputStream.write(buffer, 0, bytesRead)
                        outputStream.flush()
                    } catch (e: Exception) {
                        onStreamError()
                        break
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Send Job FAILED", e)
            onStreamError()
        } finally {
            if (audioRecorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                audioRecorder?.stop()
            }
            isRecordingActive.value = false
        }
    }

    private fun createReceiveJob(inputStream: InputStream) = coroutineScope.launch(Dispatchers.IO) {
        try {
            audioPlayer?.play()
            val buffer = ByteArray(minOutputBufferSize)
            while (currentCoroutineContext().isActive) {
                val bytesRead = try { inputStream.read(buffer, 0, buffer.size) } catch (e: Exception) { -1 }
                if (bytesRead > 0) {
                    audioPlayer?.write(buffer, 0, bytesRead)
                    speakingDebounceJob?.cancel()
                    isPeerActivelySpeaking.value = true
                    speakingDebounceJob = coroutineScope.launch {
                        delay(500)
                        isPeerActivelySpeaking.value = false
                    }
                } else {
                    onStreamError()
                    break
                }
            }
        } catch (e: Exception) {
            onStreamError()
        } finally {
            withContext(NonCancellable) { isPeerActivelySpeaking.value = false }
        }
    }

    fun toggleSpeakerphone() {
        audioManager.isSpeakerphoneOn = !audioManager.isSpeakerphoneOn
    }

    private fun setSpeakerphoneOn(on: Boolean) {
        audioManager.isSpeakerphoneOn = on
        audioManager.mode = if (on) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
    }

    fun cleanup() {
        stopStreaming()
        audioRecorder?.release()
        audioPlayer?.release()
        audioRecorder = null
        audioPlayer = null
    }
}