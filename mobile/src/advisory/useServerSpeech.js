import { useEffect, useRef, useState } from 'react';
import { AppState, Platform } from 'react-native';
import { requireOptionalNativeModule } from 'expo-modules-core';
import { apiRequest } from '../api/client';
import { microphoneAccess, splitForSpeech } from './voice.mjs';

// Older development builds still support typing and on-device speech.
const Audio = Platform.OS !== 'web' && requireOptionalNativeModule('ExpoAudio') ? require('expo-audio') : null;
const Files = Audio ? require('expo-file-system') : null;

function removeFile(file) {
  try { if (file?.exists) file.delete(); } catch { /* Already cleared from the OS cache. */ }
}

function clearPlayer(run) {
  run.subscription?.remove();
  run.player?.pause();
  run.player?.remove();
  run.player?.release();
  removeFile(run.file);
  run.subscription = run.player = run.file = null;
}

export default function useServerSpeech({ token, onText, onError, onDenied, onStartError, onPlaybackError }) {
  const [phase, setPhase] = useState('idle');
  const [playing, setPlaying] = useState(false);
  const capture = useRef(null);
  const playback = useRef(null);

  function stopPlayback() {
    const run = playback.current;
    if (!run) return;
    playback.current = null;
    clearPlayer(run);
    setPlaying(false);
  }

  async function play(text, language) {
    if (!Audio || capture.current || playback.current) return;
    const run = { chunks: splitForSpeech(text, 500) };
    playback.current = run;
    setPlaying(true);
    async function next() {
      if (playback.current !== run) return;
      try {
        clearPlayer(run);
        if (!run.chunks.length) return stopPlayback();
        const bytes = await apiRequest('/api/v1/speech/synthesize', {
          method: 'POST', token, binary: true, headers: { Accept: 'audio/wav, application/json' },
          body: JSON.stringify({ language, text: run.chunks.shift() }),
        });
        if (playback.current !== run) return;
        run.file = new Files.File(Files.Paths.cache, `agroassist-${Date.now()}.wav`);
        run.file.create();
        run.file.write(bytes);
        run.player = Audio.createAudioPlayer(run.file.uri);
        run.subscription = run.player.addListener('playbackStatusUpdate', status => {
          if (playback.current !== run) return;
          if (status.error) {
            stopPlayback();
            onPlaybackError();
          } else if (status.didJustFinish) next();
        });
        run.player.play();
      } catch {
        if (playback.current !== run) return;
        stopPlayback();
        onPlaybackError();
      }
    }
    await next();
  }

  function finish(run) {
    removeFile(run.file);
    if (capture.current === run) {
      capture.current = null;
      setPhase('idle');
    }
  }

  async function closeRecorder(run) {
    clearTimeout(run.timer);
    if (run.recorder) {
      try { await run.recorder.stop(); } catch { /* Interrupted or already stopped. */ }
      run.recorder.release();
      run.recorder = null;
    }
    await Audio.setAudioModeAsync({ allowsRecording: false }).catch(() => {});
  }

  async function stop(send = true) {
    const run = capture.current;
    if (!run || !run.ready) return;
    run.ready = false;
    setPhase(send ? 'sending' : 'stopping');
    try {
      await closeRecorder(run);
      if (run.cancelled) return;
      // Reaching the time limit ends capture, but never sends the clip automatically.
      if (!send) {
        run.ready = true;
        setPhase('recorded');
        return;
      }
      const body = new FormData();
      body.append('language', run.language);
      body.append('audio', { uri: run.file.uri, name: 'question.m4a', type: 'audio/mp4' });
      const result = await apiRequest('/api/v1/speech/transcribe', {
        token, method: 'POST', body, timeoutMs: 95000,
      });
      if (!run.cancelled) onText(result.text);
    } catch (error) {
      if (!run.cancelled) onError(error.status);
    } finally {
      if (!run.ready) finish(run);
    }
  }

  function cancel() {
    const run = capture.current;
    if (!run) return;
    run.cancelled = true;
    if (run.ready) stop(false);
  }

  async function start(language) {
    if (!Audio || capture.current) return;
    stopPlayback();
    const run = { language };
    capture.current = run;
    setPhase('starting');
    try {
      const access = await microphoneAccess(Audio, AppState, run);
      if (run.cancelled || access === 'cancelled') return;
      if (access === 'denied') return onDenied();
      if (access === 'retry') return onStartError();
      await Audio.setAudioModeAsync({ allowsRecording: true, playsInSilentMode: true });
      if (run.cancelled) return;
      const options = Audio.RecordingPresets.HIGH_QUALITY;
      run.recorder = new Audio.AudioModule.AudioRecorder({
        ...options[Platform.OS], extension: options.extension, sampleRate: options.sampleRate,
        numberOfChannels: 1, bitRate: 64000, isMeteringEnabled: false,
      });
      await run.recorder.prepareToRecordAsync();
      run.file = new Files.File(run.recorder.uri);
      if (run.cancelled || AppState.currentState !== 'active') return;
      run.recorder.record({ forDuration: 30 });
      if (!run.recorder.isRecording) return onStartError();
      run.ready = true;
      setPhase('recording');
      run.timer = setTimeout(() => stop(false), 29000);
    } catch (error) {
      if (__DEV__) console.warn('Agroassist recorder could not start', error.code ?? error.name);
      if (!run.cancelled) onStartError();
    } finally {
      if (!run.ready) {
        await closeRecorder(run);
        finish(run);
      }
    }
  }

  useEffect(() => {
    const listener = AppState.addEventListener('change', state => {
      if (state === 'background') {
        // The permission dialog can hide the activity. No recorder exists yet.
        if (!capture.current?.requestingPermission) cancel();
        stopPlayback();
      }
    });
    return () => {
      listener.remove();
      cancel();
      stopPlayback();
    };
  }, []);

  return { available: !!Audio, phase, busy: phase !== 'idle', start, stop, cancel, play, playing, stopPlayback };
}
