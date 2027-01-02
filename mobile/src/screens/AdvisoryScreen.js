import { LanguagePicker, useLanguage } from '../i18n/Language';
import { languageCode } from '../i18n/messages.mjs';
import React, { useEffect, useRef, useState } from 'react';
import {
  ActivityIndicator,
  BackHandler,
  Keyboard,
  Linking,
  Platform,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from 'react-native';
import * as Speech from 'expo-speech';
import { ExpoSpeechRecognitionModule, useSpeechRecognitionEvent } from 'expo-speech-recognition';
import { apiRequest } from '../api/client';
import { appendTranscript, createAnswerReader, recognitionAction, speechHints, speechLocale } from '../advisory/voice.mjs';
import useServerSpeech from '../advisory/useServerSpeech';
import { plainText, spokenAnswer } from '../advisory/plainText.mjs';
import RecentQuestions, { entryDetails } from '../advisory/RecentQuestions';

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', paleGreen: '#E7F1E6', amber: '#F5E8C9', error: '#A33A2B' };
const CONTEXT_FIELDS = [
  { key: 'crop', label: 'Crop', placeholder: 'e.g. tomato', maxLength: 80 },
  { key: 'growthStage', label: 'Growth stage', placeholder: 'e.g. flowering', maxLength: 80 },
  { key: 'season', label: 'Season', placeholder: 'e.g. kharif', maxLength: 40 },
  { key: 'district', label: 'District', placeholder: 'e.g. Nashik', maxLength: 100 },
];

const EMPTY_CONTEXT = { crop: '', growthStage: '', season: '', district: '' };

export default function AdvisoryScreen({ token, history }) {
  const { language, t } = useLanguage();
  const [answerLanguage, setAnswerLanguage] = useState(language);
  const [question, setQuestion] = useState('');
  const [context, setContext] = useState(EMPTY_CONTEXT);
  const [showContext, setShowContext] = useState(false);
  const [currentResponse, setResponse] = useState(null);
  const [savedEntry, setSavedEntry] = useState(null);
  const response = savedEntry?.response ?? currentResponse;
  const scroll = useRef(null);
  const historyTop = useRef(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [speaking, setSpeaking] = useState(false);
  const [reader] = useState(() => createAnswerReader(Speech));
  const [playbackError, setPlaybackError] = useState('');
  const [listening, setListening] = useState(false);
  const [preparingVoice, setPreparingVoice] = useState(false);
  const [showSettings, setShowSettings] = useState(false);
  const [voiceStatus, setVoiceStatus] = useState('');
  const [needsOfflineModel, setNeedsOfflineModel] = useState(false);
  const [downloading, setDownloading] = useState(false);
  const mountedRef = useRef(true);
  const voiceBaseRef = useRef('');
  const [showServer, setShowServer] = useState(false);
  const server = useServerSpeech({
    token,
    onText(text) {
      setQuestion(current => appendTranscript(current, text));
      setVoiceStatus('Check crop names and numbers before sending. Tap the text to correct it.');
    },
    onDenied() {
      setShowSettings(true);
      setError(voiceErrorMessage('not-allowed'));
    },
    onStartError() {
      setVoiceStatus('Recording did not start. Tap Start recording to try again.');
    },
    onError(status) {
      setError(status === 422 ? voiceErrorMessage('no-speech') :
        'Could not transcribe this recording. Try again or type your question.');
    },
    onPlaybackError() { setPlaybackError('The local voice is unavailable. Try again later.'); },
  });
  const voiceBusy = listening || preparingVoice || server.busy;

  function offerServer() {
    setShowServer(true);
    setVoiceStatus('Your phone cannot recognize this language offline.');
  }

  async function recordOnServer() {
    if (voiceBusy || busy || downloading) return;
    setVoiceStatus('');
    setShowSettings(false);
    setError('');
    setSpeaking(false);
    setPreparingVoice(true);
    await reader.stop();
    if (!mountedRef.current) return;
    setPreparingVoice(false);
    server.start(answerLanguage);
  }

  useEffect(() => { history?.load(); }, [history]);

  useSpeechRecognitionEvent('start', () => {
    if (!mountedRef.current) return;
    setListening(true);
    setVoiceStatus('Listening… tap Stop when you are finished.');
  });
  useSpeechRecognitionEvent('end', () => {
    if (!mountedRef.current) return;
    setListening(false);
    setVoiceStatus((status) => status.startsWith('Listening') ? '' : status);
  });
  useSpeechRecognitionEvent('result', (event) => {
    if (!mountedRef.current) return;
    const transcript = event.results?.[0]?.transcript?.trim();
    if (!transcript) return;
    setQuestion(appendTranscript(voiceBaseRef.current, transcript));
    setVoiceStatus(event.isFinal ? 'Check crop names and numbers before sending. Tap the text to correct it.' : 'Listening…');
  });
  useSpeechRecognitionEvent('error', (event) => {
    if (!mountedRef.current || event.error === 'aborted') return;
    setListening(false);
    setVoiceStatus('');
    const action = recognitionAction(event, Platform.OS);
    if (action === 'settings') {
      setShowSettings(true);
      setError(voiceErrorMessage('not-allowed'));
      return;
    }
    if (action === 'download') {
      setNeedsOfflineModel(true);
      setShowServer(true);
      setVoiceStatus('The offline speech model is not installed yet. Download it, then try again.');
      return;
    }
    if (action === 'server') return offerServer();
    setError(voiceErrorMessage(event.error));
  });

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      ExpoSpeechRecognitionModule.abort();
      reader.stop();
    };
  }, [reader]);

  async function toggleVoiceInput() {
    if (listening) {
      ExpoSpeechRecognitionModule.stop();
      return;
    }

    if (preparingVoice || busy || server.busy) return;
    server.stopPlayback();
    setShowServer(false);
    setPreparingVoice(true);
    setError('');
    setShowSettings(false);
    setVoiceStatus('');
    setNeedsOfflineModel(false);
    try {
      await reader.stop();
      if (!mountedRef.current) return;
      setSpeaking(false);
      // This version of the native module selects Android's on-device service on API 33+.
      if ((Platform.OS === 'android' && Platform.Version < 33) ||
          !ExpoSpeechRecognitionModule.supportsOnDeviceRecognition()) {
        return offerServer();
      }

      const permission = await ExpoSpeechRecognitionModule.requestMicrophonePermissionsAsync();
      if (!mountedRef.current) return;
      if (!permission.granted) {
        setShowSettings(true);
        setError(voiceErrorMessage('not-allowed'));
        return;
      }

      let locale = speechLocale(answerLanguage);
      if (Platform.OS === 'android') {
        try {
          const { installedLocales } = await ExpoSpeechRecognitionModule.getSupportedLocales({});
          locale = speechLocale(answerLanguage, installedLocales);
        } catch {
          // Some services support offline speech but cannot list installed languages.
        }
      }

      if (!mountedRef.current) return;
      voiceBaseRef.current = question.trim();
      setListening(true);
      ExpoSpeechRecognitionModule.start({
        lang: locale,
        contextualStrings: speechHints(answerLanguage, context),
        interimResults: true,
        continuous: false,
        requiresOnDeviceRecognition: true,
        addsPunctuation: true,
      });
    } catch {
      if (!mountedRef.current) return;
      setListening(false);
      offerServer();
    } finally {
      if (mountedRef.current) setPreparingVoice(false);
    }
  }

  async function downloadOfflineModel() {
    if (downloading) return;
    setDownloading(true);
    setError('');
    setVoiceStatus('Follow the Android download prompt. You can type a question while you wait.');
    try {
      const download = await ExpoSpeechRecognitionModule.androidTriggerOfflineModelDownload({ locale: speechLocale(answerLanguage) });
      if (!mountedRef.current) return;
      if (download.status === 'download_success') {
        setNeedsOfflineModel(false);
        setShowServer(false);
        setVoiceStatus('Offline speech model installed. Tap Speak to try again.');
      } else if (download.status === 'download_scheduled') {
        setVoiceStatus('Speech model download is scheduled. Try Speak again after it completes.');
      } else {
        setVoiceStatus('Complete the Android model download prompt, then tap Speak again.');
      }
    } catch {
      if (!mountedRef.current) return;
      setVoiceStatus('');
      setError('Could not download the offline model. Check your connection and the offline speech settings on your device.');
    } finally {
      if (mountedRef.current) setDownloading(false);
    }
  }

  async function ask() {
    const trimmedQuestion = question.trim();
    if (!trimmedQuestion) {
      setError('Type a farming question to get started.');
      return;
    }

    setBusy(true);
    setError('');
    setShowSettings(false);
    setVoiceStatus('');
    setPlaybackError('');
    setResponse(null);
    server.stopPlayback();
    await reader.stop();
    setSpeaking(false);
    try {
      const farmContext = Object.fromEntries(
        Object.entries(context).filter(([, value]) => value.trim()).map(([key, value]) => [key, value.trim()]),
      );
      const result = await apiRequest('/api/v1/advisories', {
        token,
        method: 'POST',
        body: JSON.stringify({
          question: trimmedQuestion,
          language: answerLanguage,
          ...(Object.keys(farmContext).length ? { context: farmContext } : {}),
        }),
      });
      const answer = { ...result, language: languageCode(result.language ?? answerLanguage), answer: plainText(result.answer), whyThisAdvice: plainText(result.whyThisAdvice) };
      // Save even if the farmer switched tabs while the answer was being generated.
      history?.add(trimmedQuestion, farmContext, answer);
      if (mountedRef.current) setResponse(answer);
    } catch (requestError) {
      if (!mountedRef.current) return;
      if (requestError.status === 503 || requestError.status === 502) {
        setError('Farming advice is temporarily unavailable. Your question is still here. Try again later.');
      } else {
        setError(requestError.message || 'The advisory could not be generated. Try again.');
      }
    } finally {
      if (mountedRef.current) setBusy(false);
    }
  }

  async function toggleSpeech() {
    if (!response?.answer || voiceBusy) return;
    if (server.playing) return server.stopPlayback();
    if (speaking) {
      await reader.stop();
      setSpeaking(false);
      return;
    }

    setPlaybackError('');
    setSpeaking(true);
    reader.read(spokenAnswer(response), () => setSpeaking(false), () => {
      setSpeaking(false);
      setPlaybackError('Could not read this answer aloud. Check the selected voice in your text-to-speech settings.');
    }, languageCode(response.language));
  }

  async function openSource(url) {
    if (!/^https?:\/\//i.test(url || '')) return;
    try { await Linking.openURL(url); } catch { setError('This source link could not be opened on the device.'); }
  }

  function changeLanguage(code) {
    setShowServer(false);
    if (code !== answerLanguage) {
      server.stopPlayback();
      reader.stop();
      setSpeaking(false);
      setPlaybackError('');
      setResponse(null);
    }
    setAnswerLanguage(code);
    setNeedsOfflineModel(false);
    setShowSettings(false);
    setVoiceStatus('');
    setError('');
  }

  function updateContext(key, value) {
    setContext((current) => ({ ...current, [key]: value }));
  }

  function showSaved(entry) {
    Keyboard.dismiss();
    server.stopPlayback();
    reader.stop();
    setSpeaking(false);
    setPlaybackError('');
    setError('');
    setSavedEntry(entry);
    scroll.current?.scrollTo({ y: 0, animated: false });
  }

  function reuseQuestion() {
    changeLanguage(languageCode(savedEntry.response.language));
    setQuestion(savedEntry.question);
    setContext({ ...EMPTY_CONTEXT, ...savedEntry.context });
    setShowContext(Object.keys(savedEntry.context).length > 0);
    setVoiceStatus('');
    setResponse(null);
    showSaved(null);
  }

  useEffect(() => {
    if (!savedEntry || Platform.OS !== 'android') return;
    const back = BackHandler.addEventListener('hardwareBackPress', () => {
      showSaved(null);
      return true;
    });
    return () => back.remove();
  }, [savedEntry]);

  const confidence = response?.generalAi ? null : response?.confidence;
  const badge = response?.generalAi ? 'GENERAL AI ANSWER' : response?.sourceOnly ? 'RELATED SOURCE'
    : response?.needsMoreContext ? 'EVIDENCE LIMITED' : 'ADVISORY';

  const form = (
    <>
      <Text style={styles.eyebrow}>{t('FARMING HELP')}</Text>
      <View style={styles.savedActions}>
        <Text style={styles.heading}>{t('Ask an advisor')}</Text>
        {!!history && (
          <TouchableOpacity accessibilityRole="button" style={styles.historyButton} accessibilityLabel={t('Jump to recent questions')}
            onPress={() => scroll.current?.scrollTo({ y: historyTop.current, animated: true })}>
            <Text style={styles.historyLink}>{t('Recent ↓')}</Text>
          </TouchableOpacity>
        )}
      </View>
      <Text style={styles.subtitle}>{t('Choose the language for voice input and your answer. You can also type in mixed languages.')}</Text>

      <View style={styles.formCard}>
        <View style={styles.inputHeading}>
          <Text style={styles.label}>{t('What would you like help with?')}</Text>
        </View>
        <LanguagePicker value={answerLanguage} onChange={changeLanguage} disabled={busy || voiceBusy || downloading} />
        <TextInput
          accessibilityLabel={t('Your farming question')}
          style={styles.questionInput}
          value={question}
          onChangeText={setQuestion}
          placeholder={t('Describe a crop problem or ask a farming question…')}
          placeholderTextColor="#93A095"
          multiline
          maxLength={2000}
          textAlignVertical="top"
          autoCapitalize="sentences"
          autoCorrect
          editable={!voiceBusy && !busy}
        />
        <View style={styles.inputFooter}>
          <Text style={styles.characterCount}>{question.length}/2000</Text>
          <TouchableOpacity
            accessibilityRole="button"
            accessibilityLabel={listening ? t('Stop voice input') : t('Start voice input')}
            accessibilityState={{ selected: listening }}
            style={[styles.voiceButton, listening && styles.voiceButtonActive, busy && styles.askButtonDisabled]}
            onPress={toggleVoiceInput}
            disabled={busy || preparingVoice || server.busy || downloading}
          >
            <Text style={[styles.voiceButtonText, listening && styles.voiceButtonTextActive]}>{preparingVoice ? t('Starting…') : listening ? t('■ Stop') : t('🎙 Speak')}</Text>
          </TouchableOpacity>
        </View>
        {!!voiceStatus && <Text style={styles.voiceStatus}>{t(voiceStatus)}</Text>}
        {showSettings && (
          <TouchableOpacity accessibilityRole="button" style={styles.modelButton}
            onPress={() => Linking.openSettings().catch(() => setError('Open your device settings and allow microphone access for Agroassist.'))}>
            <Text style={styles.modelButtonText}>{t('Open app settings')}</Text>
          </TouchableOpacity>
        )}
        {needsOfflineModel && !server.busy && Platform.OS === 'android' && (
          <TouchableOpacity accessibilityRole="button" style={styles.modelButton} onPress={downloadOfflineModel} disabled={downloading}>
            <Text style={styles.modelButtonText}>{downloading ? t('Waiting for Android…') : t('Download offline model')}</Text>
          </TouchableOpacity>
        )}
        {!showServer && !voiceBusy && (
          <TouchableOpacity accessibilityRole="button" disabled={busy} onPress={() => setShowServer(true)}>
            <Text style={styles.serverLink}>{t('Use local server for voice input')}</Text>
          </TouchableOpacity>
        )}
        {showServer && (
          <View style={styles.serverPanel}>
            {!server.available ? <Text style={styles.inputTip}>{t('Install the updated app to use server speech.')}</Text> :
              server.phase === 'idle' ? (
                <>
                  <Text style={styles.serverCopy}>{t('Record up to 30 seconds. Tap Transcribe to send the clip to your Agroassist server. Review the text before asking.')}</Text>
                  <TouchableOpacity accessibilityRole="button" style={styles.modelButton} disabled={busy || voiceBusy || downloading} onPress={recordOnServer}>
                    <Text style={styles.modelButtonText}>{t('Start recording')}</Text>
                  </TouchableOpacity>
                </>
              ) : server.phase === 'recording' || server.phase === 'recorded' ? (
                <>
                  <Text accessibilityLiveRegion="polite" style={styles.serverCopy}>{server.phase === 'recording' ? t('Recording…') : t('Recording stopped.')}</Text>
                  <View style={styles.savedActions}>
                    <TouchableOpacity accessibilityRole="button" style={styles.modelButton} onPress={() => server.stop()}>
                      <Text style={styles.modelButtonText}>{server.phase === 'recording' ? t('Stop and transcribe') : t('Transcribe')}</Text>
                    </TouchableOpacity>
                    <TouchableOpacity accessibilityRole="button" onPress={server.cancel}>
                      <Text style={styles.serverLink}>{t('Cancel')}</Text>
                    </TouchableOpacity>
                  </View>
                </>
              ) : (
                <Text accessibilityLiveRegion="polite" style={styles.serverCopy}>{server.phase === 'sending' ? t('Transcribing…') : t('Please wait…')}</Text>
              )}
          </View>
        )}

        <TouchableOpacity
          style={styles.contextToggle}
          accessibilityRole="button"
          accessibilityState={{ expanded: showContext }}
          onPress={() => setShowContext((visible) => !visible)}
        >
          <View style={styles.contextMark}><Text style={styles.contextPlus}>{showContext ? '−' : '+'}</Text></View>
          <View style={styles.contextCopy}>
            <Text style={styles.contextTitle}>{t('Add farm context')}</Text>
            <Text style={styles.contextHint}>{t('Crop, stage, season, and district can improve relevance.')}</Text>
          </View>
          <Text style={styles.chevron}>{showContext ? '⌃' : '⌄'}</Text>
        </TouchableOpacity>

        {showContext && (
          <View style={styles.contextFields}>
            {CONTEXT_FIELDS.map((field) => (
              <View key={field.key} style={styles.contextField}>
                <Text style={styles.fieldLabel}>{t(field.label)}</Text>
                <TextInput
                  accessibilityLabel={t(field.label)}
                  editable={!busy}
                  value={context[field.key]}
                  onChangeText={(value) => updateContext(field.key, value)}
                  style={styles.contextInput}
                  placeholder={t(field.placeholder)}
                  placeholderTextColor="#93A095"
                  maxLength={field.maxLength}
                  autoCapitalize="words"
                />
              </View>
            ))}
          </View>
        )}

        {!!error && <Text accessibilityRole="alert" style={styles.error}>{t(error)}</Text>}

        <TouchableOpacity
          accessibilityRole="button"
          style={[styles.askButton, (busy || voiceBusy || !question.trim()) && styles.askButtonDisabled]}
          onPress={ask}
          disabled={busy || voiceBusy || !question.trim()}
        >
          {busy ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.askButtonText}>{t('Get advice  →')}</Text>}
        </TouchableOpacity>
        <Text style={styles.aiNote}>{t('We check sources first. If none answer your question, you may see a general AI answer.')}</Text>
      </View>
    </>
  );

  return (
    <ScrollView ref={scroll} style={styles.page} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      {savedEntry ? (
        <View>
          <View style={styles.savedActions}>
            <TouchableOpacity accessibilityRole="button" style={styles.historyButton} onPress={() => showSaved(null)}>
              <Text style={styles.historyLink}>{t('‹ Back to Ask')}</Text>
            </TouchableOpacity>
            <TouchableOpacity accessibilityRole="button" style={styles.historyButton} onPress={reuseQuestion}>
              <Text style={styles.historyLink}>{t('Use question')}</Text>
            </TouchableOpacity>
          </View>
          <Text style={styles.eyebrow}>{t('SAVED ANSWER')}</Text>
          <Text accessibilityRole="header" style={styles.savedQuestion}>{savedEntry.question}</Text>
          <Text style={styles.savedDate}>{entryDetails(savedEntry)}</Text>
          {!!error && <Text accessibilityRole="alert" style={styles.error}>{t(error)}</Text>}
        </View>
      ) : form}

      {busy && (
        <View style={styles.waitCard}>
          <ActivityIndicator color={COLORS.green} />
          <Text style={styles.waitTitle}>{t('Checking trusted sources')}</Text>
          <Text style={styles.waitText}>{t('Matching your question with the agricultural knowledge base…')}</Text>
        </View>
      )}

      {!!response && !busy && (
        <View style={styles.results}>
          <View style={[styles.answerCard, response.needsMoreContext && styles.cautionCard]}>
            <View style={styles.answerHeader}>
              <View style={styles.answerBadge}><Text style={styles.answerBadgeText}>{t(badge)}</Text></View>
              <TouchableOpacity accessibilityRole="button" onPress={toggleSpeech} disabled={voiceBusy}
                style={[styles.speakButton, voiceBusy && styles.askButtonDisabled]}>
                <Text style={styles.speakIcon}>{speaking || server.playing ? '■' : '◖'}</Text>
                <Text style={styles.speakText}>{speaking || server.playing ? t('Stop') : t('Read aloud')}</Text>
              </TouchableOpacity>
            </View>
            {!!playbackError && !server.playing && (
              <>
                <Text accessibilityRole="alert" style={styles.limitationText}>{t(playbackError)}</Text>
                {server.available && !speaking && (
                  <TouchableOpacity accessibilityRole="button" style={styles.modelButton} disabled={voiceBusy}
                    onPress={() => server.play(spokenAnswer(response), languageCode(response.language))}>
                    <Text style={styles.modelButtonText}>{t('Read aloud using Agroassist server')}</Text>
                  </TouchableOpacity>
                )}
              </>
            )}
            {response.generalAi && <Text accessibilityRole="alert" style={styles.aiWarning}>{response.whyThisAdvice}</Text>}
            <Text style={styles.answerText}>{response.answer}</Text>
            {response.needsMoreContext && !response.sourceOnly && !response.generalAi && (
              <Text style={styles.limitationText}>{t('The available sources did not provide enough evidence for a specific recommendation. Add more crop details or consult a local agriculture officer before taking action.')}</Text>
            )}
          </View>

          {!!confidence && (
            <View style={styles.confidenceCard}>
              <View style={styles.confidenceTop}>
                <View>
                  <Text style={styles.sectionLabel}>{t('RETRIEVAL CONFIDENCE')}</Text>
                  <Text style={styles.confidenceLevel}>{t(confidence.level + ' match')}</Text>
                </View>
                <Text style={styles.confidenceScore}>{Math.round(confidence.score * 100)}%</Text>
              </View>
              <View style={styles.meterTrack}><View style={[styles.meterFill, { width: `${Math.max(0, Math.min(100, confidence.score * 100))}%` }]} /></View>
              <Text style={styles.confidenceBasis}>{confidence.basis}</Text>
            </View>
          )}

          {!!response.whyThisAdvice && !response.generalAi && (
            <View style={styles.whyCard}>
              <View style={styles.whyIcon}><Text style={styles.whyGlyph}>i</Text></View>
              <View style={styles.whyCopy}>
                <Text style={styles.whyTitle}>{t('Why this advice?')}</Text>
                <Text style={styles.whyText}>{response.whyThisAdvice}</Text>
              </View>
            </View>
          )}

          {!response.generalAi && <View style={styles.sourcesHeading}>
            <View>
              <Text style={styles.resultsTitle}>{t('Sources used')}</Text>
              <Text style={styles.resultsSubtitle}>{t('Passages that support this answer')}</Text>
            </View>
            <Text style={styles.sourceCount}>{response.citations?.length || 0}</Text>
          </View>}
          {response.citations?.length ? (
            <View style={styles.sourceList}>
              {response.citations.map((citation, index) => (
                <View key={`${citation.sourceId || citation.title}-${index}`} style={styles.sourceCard}>
                  <View style={styles.sourceNumber}><Text style={styles.sourceNumberText}>{index + 1}</Text></View>
                  <View style={styles.sourceCopy}>
                    <Text style={styles.sourceOrganization}>{citation.organization || t('Agricultural source')}{citation.page ? ` · p. ${citation.page}` : ''}</Text>
                    <Text style={styles.sourceTitle}>{citation.title || t('Untitled document')}</Text>
                    {!!citation.excerpt && <Text style={styles.excerpt} numberOfLines={4}>
                      {citation.summary ? `${t('Source summary')} · ${citation.excerpt}` : `“${citation.excerpt}”`}
                    </Text>}
                    {!!citation.url && (
                      <TouchableOpacity onPress={() => openSource(citation.url)} accessibilityRole="link">
                        <Text style={styles.sourceLink}>{t('View source ↗')}</Text>
                      </TouchableOpacity>
                    )}
                  </View>
                </View>
              ))}
            </View>
          ) : !response.generalAi && (
            <View style={styles.noSources}><Text style={styles.noSourcesText}>{t('No supporting citations were returned for this answer.')}</Text></View>
          )}
          {!response.generalAi && <Text style={styles.disclaimer}>{t('Use this as guidance, confirm the issue in the field, and follow local agricultural advice for treatment decisions.')}</Text>}
        </View>
      )}
      {!!history && !savedEntry && (
        <RecentQuestions history={history} onOpen={showSaved} disabled={busy || voiceBusy || downloading}
          onLayout={event => { historyTop.current = event.nativeEvent.layout.y; }} />
      )}
    </ScrollView>
  );
}

function voiceErrorMessage(code) {
  if (code === 'not-allowed') return 'Microphone permission was denied. Allow it in device settings or type your question.';
  if (code === 'no-speech' || code === 'speech-timeout') return 'No speech was detected. Try again in a quiet place or type your question.';
  return 'Voice input did not complete. Please try again or type your question.';
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { paddingHorizontal: 20, paddingTop: 25, paddingBottom: 32 },
  eyebrow: { color: COLORS.green, fontSize: 10, fontWeight: '800', letterSpacing: 1.2 },
  heading: { flex: 1, color: COLORS.ink, fontSize: 29, fontWeight: '800', letterSpacing: -0.5, marginTop: 7 },
  savedActions: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', flexWrap: 'wrap', gap: 8 },
  historyButton: { minHeight: 44, justifyContent: 'center' },
  historyLink: { fontSize: 13, fontWeight: '700', color: COLORS.green },
  savedQuestion: { fontSize: 21, lineHeight: 28, fontWeight: '800', color: COLORS.ink, marginTop: 8 },
  savedDate: { fontSize: 12, lineHeight: 18, color: '#526657', marginTop: 6 },
  subtitle: { color: COLORS.muted, fontSize: 13, lineHeight: 19, marginTop: 5, marginBottom: 18 },
  formCard: { backgroundColor: COLORS.white, borderRadius: 20, padding: 16, borderWidth: 1, borderColor: COLORS.line },
  inputHeading: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 10 },
  label: { color: COLORS.ink, fontSize: 13, fontWeight: '800' },
  questionInput: { minHeight: 125, borderRadius: 13, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', padding: 13, color: COLORS.ink, fontSize: 14, lineHeight: 21 },
  characterCount: { color: '#8A988D', fontSize: 10, textAlign: 'right', marginTop: 6 },
  inputFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 5 },
  voiceButton: { minHeight: 34, borderRadius: 10, borderWidth: 1, borderColor: '#B8D0B7', paddingHorizontal: 11, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center' },
  voiceButtonActive: { borderColor: COLORS.error, backgroundColor: '#FBEAE6' },
  voiceButtonText: { color: COLORS.green, fontSize: 10, fontWeight: '800' },
  voiceButtonTextActive: { color: COLORS.error },
  voiceStatus: { color: COLORS.green, fontSize: 10, lineHeight: 15, marginTop: 5 },
  serverLink: { color: COLORS.green, fontSize: 12, fontWeight: '700', paddingVertical: 12 },
  serverPanel: { marginTop: 8, padding: 12, backgroundColor: COLORS.paper, borderRadius: 12 },
  serverCopy: { fontSize: 13, lineHeight: 19, color: COLORS.ink },
  modelButton: { alignSelf: 'flex-start', minHeight: 42, borderRadius: 10, borderWidth: 1, borderColor: '#D6C390', paddingHorizontal: 10, marginTop: 7, justifyContent: 'center', backgroundColor: '#FFF9E8' },
  modelButtonText: { color: '#705D2E', fontSize: 12, fontWeight: '800' },
  inputTip: { color: COLORS.muted, fontSize: 9, lineHeight: 14, marginTop: 7 },
  contextToggle: { flexDirection: 'row', alignItems: 'center', paddingTop: 15, marginTop: 5, borderTopWidth: 1, borderTopColor: '#EDF1EA' },
  contextMark: { width: 30, height: 30, borderRadius: 10, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center', marginRight: 10 },
  contextPlus: { color: COLORS.green, fontSize: 21, lineHeight: 24, fontWeight: '500' },
  contextCopy: { flex: 1 },
  contextTitle: { color: COLORS.ink, fontSize: 12, fontWeight: '800' },
  contextHint: { color: COLORS.muted, fontSize: 10, marginTop: 3 },
  chevron: { color: COLORS.muted, fontSize: 21, paddingHorizontal: 3 },
  contextFields: { marginTop: 13 },
  contextField: { marginBottom: 10 },
  fieldLabel: { color: COLORS.ink, fontSize: 11, fontWeight: '700', marginBottom: 6 },
  contextInput: { minHeight: 42, borderRadius: 11, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', paddingHorizontal: 12, color: COLORS.ink, fontSize: 13 },
  error: { color: COLORS.error, fontSize: 12, lineHeight: 17, marginTop: 12 },
  askButton: { minHeight: 50, borderRadius: 13, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center', marginTop: 15 },
  askButtonDisabled: { opacity: 0.72 },
  askButtonText: { color: COLORS.white, fontSize: 14, fontWeight: '800' },
  waitCard: { alignItems: 'center', backgroundColor: COLORS.white, borderColor: COLORS.line, borderWidth: 1, borderRadius: 18, padding: 22, marginTop: 16 },
  waitTitle: { color: COLORS.ink, fontSize: 14, fontWeight: '800', marginTop: 12 },
  waitText: { color: COLORS.muted, fontSize: 12, lineHeight: 18, textAlign: 'center', marginTop: 5 },
  results: { marginTop: 18 },
  answerCard: { backgroundColor: COLORS.ink, borderRadius: 20, padding: 17 },
  cautionCard: { backgroundColor: '#49442F' },
  answerHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginBottom: 14 },
  answerBadge: { flexShrink: 1, alignSelf: 'flex-start', borderWidth: 1, borderColor: '#77917C', borderRadius: 9, paddingHorizontal: 9, paddingVertical: 5 },
  answerBadgeText: { color: '#D6E8D4', fontSize: 9, fontWeight: '800', letterSpacing: 0.8 },
  speakButton: { flexDirection: 'row', alignItems: 'center', gap: 6, paddingVertical: 5, paddingHorizontal: 8 },
  speakIcon: { color: '#D6E8D4', fontSize: 14 },
  speakText: { color: '#D6E8D4', fontSize: 11, fontWeight: '700' },
  answerText: { color: COLORS.white, fontSize: 15, lineHeight: 23 },
  aiWarning: { color: '#FFF1C5', fontWeight: '600', fontSize: 14, lineHeight: 21, marginBottom: 14 },
  aiNote: { color: COLORS.muted, fontSize: 12, lineHeight: 18, marginTop: 10 },
  limitationText: { color: '#F2E4B7', fontSize: 11, lineHeight: 17, marginTop: 13, paddingTop: 12, borderTopWidth: 1, borderTopColor: '#706A4F' },
  confidenceCard: { backgroundColor: COLORS.white, borderColor: COLORS.line, borderWidth: 1, borderRadius: 17, padding: 15, marginTop: 11 },
  confidenceTop: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center' },
  sectionLabel: { color: COLORS.muted, fontSize: 9, fontWeight: '800', letterSpacing: 0.9 },
  confidenceLevel: { color: COLORS.ink, fontSize: 14, fontWeight: '800', textTransform: 'capitalize', marginTop: 4 },
  confidenceScore: { color: COLORS.green, fontSize: 23, fontWeight: '800' },
  meterTrack: { height: 6, borderRadius: 4, backgroundColor: '#EAF0E9', marginTop: 11, overflow: 'hidden' },
  meterFill: { height: 6, borderRadius: 4, backgroundColor: COLORS.green },
  confidenceBasis: { color: COLORS.muted, fontSize: 10, lineHeight: 15, marginTop: 9 },
  whyCard: { flexDirection: 'row', gap: 10, borderRadius: 16, backgroundColor: '#EFF5EC', borderWidth: 1, borderColor: '#DCE9D8', padding: 14, marginTop: 11 },
  whyIcon: { width: 23, height: 23, borderRadius: 8, backgroundColor: COLORS.white, alignItems: 'center', justifyContent: 'center' },
  whyGlyph: { color: COLORS.green, fontSize: 14, fontWeight: '800' },
  whyCopy: { flex: 1 },
  whyTitle: { color: COLORS.ink, fontSize: 12, fontWeight: '800' },
  whyText: { color: COLORS.muted, fontSize: 12, lineHeight: 18, marginTop: 4 },
  sourcesHeading: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginTop: 22, marginBottom: 11 },
  resultsTitle: { color: COLORS.ink, fontSize: 17, fontWeight: '800' },
  resultsSubtitle: { color: COLORS.muted, fontSize: 10, marginTop: 3 },
  sourceCount: { color: COLORS.green, backgroundColor: COLORS.paleGreen, minWidth: 28, height: 28, borderRadius: 10, overflow: 'hidden', textAlign: 'center', textAlignVertical: 'center', fontSize: 12, fontWeight: '800', paddingTop: 6 },
  sourceList: { gap: 9 },
  sourceCard: { flexDirection: 'row', alignItems: 'flex-start', gap: 10, backgroundColor: COLORS.white, borderRadius: 15, borderWidth: 1, borderColor: COLORS.line, padding: 13 },
  sourceNumber: { width: 25, height: 25, borderRadius: 9, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center' },
  sourceNumberText: { color: COLORS.green, fontSize: 11, fontWeight: '800' },
  sourceCopy: { flex: 1 },
  sourceOrganization: { color: COLORS.green, fontSize: 9, fontWeight: '800', textTransform: 'uppercase', letterSpacing: 0.4 },
  sourceTitle: { color: COLORS.ink, fontSize: 13, lineHeight: 18, fontWeight: '800', marginTop: 4 },
  excerpt: { color: COLORS.muted, fontSize: 11, lineHeight: 16, marginTop: 7 },
  sourceLink: { color: COLORS.green, fontSize: 11, fontWeight: '800', marginTop: 8 },
  noSources: { backgroundColor: COLORS.white, padding: 15, borderRadius: 14, borderWidth: 1, borderColor: COLORS.line },
  noSourcesText: { color: COLORS.muted, fontSize: 11, lineHeight: 16 },
  disclaimer: { color: '#87948A', fontSize: 10, lineHeight: 15, textAlign: 'center', marginTop: 15 },
});
