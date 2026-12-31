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
import { appendTranscript, createAnswerReader, DEFAULT_ENGLISH, englishLocale } from '../advisory/voice.mjs';
import { plainText } from '../advisory/plainText.mjs';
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
  const voiceBusy = listening || preparingVoice;

  useEffect(() => { history?.load(); }, [history]);

  useSpeechRecognitionEvent('start', () => {
    if (!mountedRef.current) return;
    setListening(true);
    setVoiceStatus('Listening in English… tap Stop when you are finished.');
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
    setVoiceStatus(event.isFinal ? 'Voice input added. Review it before sending.' : 'Listening…');
  });
  useSpeechRecognitionEvent('error', (event) => {
    if (!mountedRef.current || event.error === 'aborted') return;
    setListening(false);
    setVoiceStatus('');
    // Android maps insufficient permission (9) to service-not-allowed.
    if (event.error === 'not-allowed' || (Platform.OS === 'android' && event.code === 9)) {
      setShowSettings(true);
      setError(voiceErrorMessage('not-allowed'));
      return;
    }
    // Only an unavailable model (13) can be downloaded. Unsupported languages (12) cannot.
    if (event.error === 'language-not-supported' && Platform.OS === 'android' && event.code === 13) {
      setNeedsOfflineModel(true);
      setError('The offline English speech model is not installed yet. Download it, then try again.');
      return;
    }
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

    if (preparingVoice || busy) return;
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
        throw new Error('This device does not support on-device speech recognition. You can still type your question.');
      }

      const permission = await ExpoSpeechRecognitionModule.requestMicrophonePermissionsAsync();
      if (!mountedRef.current) return;
      if (!permission.granted) {
        setShowSettings(true);
        setError(voiceErrorMessage('not-allowed'));
        return;
      }

      let locale = DEFAULT_ENGLISH;
      if (Platform.OS === 'android') {
        try {
          const { installedLocales } = await ExpoSpeechRecognitionModule.getSupportedLocales({});
          locale = englishLocale(installedLocales);
        } catch {
          // Some services support offline speech but cannot list installed languages.
        }
      }

      if (!mountedRef.current) return;
      voiceBaseRef.current = question.trim();
      setListening(true);
      ExpoSpeechRecognitionModule.start({
        lang: locale,
        interimResults: true,
        continuous: false,
        requiresOnDeviceRecognition: true,
        addsPunctuation: true,
      });
    } catch (voiceError) {
      if (!mountedRef.current) return;
      setListening(false);
      setError(voiceError.message || 'Could not start voice input. Please type your question instead.');
    } finally {
      if (mountedRef.current) setPreparingVoice(false);
    }
  }

  async function downloadOfflineEnglishModel() {
    if (downloading) return;
    setDownloading(true);
    setError('');
    setVoiceStatus('Follow the Android download prompt. You can type a question while you wait.');
    try {
      const download = await ExpoSpeechRecognitionModule.androidTriggerOfflineModelDownload({ locale: DEFAULT_ENGLISH });
      if (!mountedRef.current) return;
      if (download.status === 'download_success') {
        setNeedsOfflineModel(false);
        setVoiceStatus('English offline speech model installed. Tap Speak to try again.');
      } else if (download.status === 'download_scheduled') {
        setVoiceStatus('English speech model download is scheduled. Try Speak again after it completes.');
      } else {
        setVoiceStatus('Complete the Android model download prompt, then tap Speak again.');
      }
    } catch {
      if (!mountedRef.current) return;
      setVoiceStatus('');
      setError('Could not download the English model. Check your connection and the offline speech settings on your device.');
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
          language: 'en',
          ...(Object.keys(farmContext).length ? { context: farmContext } : {}),
        }),
      });
      const answer = { ...result, answer: plainText(result.answer), whyThisAdvice: plainText(result.whyThisAdvice) };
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
    if (speaking) {
      await reader.stop();
      setSpeaking(false);
      return;
    }

    setPlaybackError('');
    setSpeaking(true);
    reader.read(response.answer, () => setSpeaking(false), () => {
      setSpeaking(false);
      setPlaybackError('Could not read this answer aloud. Check the English voice in your text-to-speech settings.');
    });
  }

  async function openSource(url) {
    if (!/^https?:\/\//i.test(url || '')) return;
    try { await Linking.openURL(url); } catch { setError('This source link could not be opened on the device.'); }
  }

  function updateContext(key, value) {
    setContext((current) => ({ ...current, [key]: value }));
  }

  function showSaved(entry) {
    Keyboard.dismiss();
    reader.stop();
    setSpeaking(false);
    setPlaybackError('');
    setError('');
    setSavedEntry(entry);
    scroll.current?.scrollTo({ y: 0, animated: false });
  }

  function reuseQuestion() {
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

  const confidence = response?.confidence;

  const form = (
    <>
      <Text style={styles.eyebrow}>SOURCE-GROUNDED FARMING HELP</Text>
      <View style={styles.savedActions}>
        <Text style={styles.heading}>Ask an advisor</Text>
        {!!history && (
          <TouchableOpacity accessibilityRole="button" style={styles.historyButton} accessibilityLabel="Jump to recent questions"
            onPress={() => scroll.current?.scrollTo({ y: historyTop.current, animated: true })}>
            <Text style={styles.historyLink}>Recent ↓</Text>
          </TouchableOpacity>
        )}
      </View>
      <Text style={styles.subtitle}>Get an English answer grounded in your agricultural knowledge sources.</Text>

      <View style={styles.formCard}>
        <View style={styles.inputHeading}>
          <Text style={styles.label}>What would you like help with?</Text>
          <Text style={styles.languagePill}>ENGLISH</Text>
        </View>
        <TextInput
          accessibilityLabel="Your farming question"
          style={styles.questionInput}
          value={question}
          onChangeText={setQuestion}
          placeholder="Describe a crop problem or ask a farming question…"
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
            accessibilityLabel={listening ? 'Stop voice input' : 'Start English voice input'}
            accessibilityState={{ selected: listening }}
            style={[styles.voiceButton, listening && styles.voiceButtonActive, busy && styles.askButtonDisabled]}
            onPress={toggleVoiceInput}
            disabled={busy || preparingVoice}
          >
            <Text style={[styles.voiceButtonText, listening && styles.voiceButtonTextActive]}>{preparingVoice ? 'Starting…' : listening ? '■ Stop' : '🎙 Speak'}</Text>
          </TouchableOpacity>
        </View>
        {!!voiceStatus && <Text style={styles.voiceStatus}>{voiceStatus}</Text>}
        {showSettings && (
          <TouchableOpacity accessibilityRole="button" style={styles.modelButton}
            onPress={() => Linking.openSettings().catch(() => setError('Open your device settings and allow microphone access for Agroassist.'))}>
            <Text style={styles.modelButtonText}>Open app settings</Text>
          </TouchableOpacity>
        )}
        {needsOfflineModel && Platform.OS === 'android' && (
          <TouchableOpacity accessibilityRole="button" style={styles.modelButton} onPress={downloadOfflineEnglishModel} disabled={downloading}>
            <Text style={styles.modelButtonText}>{downloading ? 'Waiting for Android…' : 'Download English offline model'}</Text>
          </TouchableOpacity>
        )}
        <Text style={styles.inputTip}>Voice input uses on-device English speech recognition. Spoken audio is not sent to Agroassist.</Text>

        <TouchableOpacity
          style={styles.contextToggle}
          accessibilityRole="button"
          accessibilityState={{ expanded: showContext }}
          onPress={() => setShowContext((visible) => !visible)}
        >
          <View style={styles.contextMark}><Text style={styles.contextPlus}>{showContext ? '−' : '+'}</Text></View>
          <View style={styles.contextCopy}>
            <Text style={styles.contextTitle}>Add farm context</Text>
            <Text style={styles.contextHint}>Crop, stage, season, and district can improve relevance.</Text>
          </View>
          <Text style={styles.chevron}>{showContext ? '⌃' : '⌄'}</Text>
        </TouchableOpacity>

        {showContext && (
          <View style={styles.contextFields}>
            {CONTEXT_FIELDS.map((field) => (
              <View key={field.key} style={styles.contextField}>
                <Text style={styles.fieldLabel}>{field.label}</Text>
                <TextInput
                  accessibilityLabel={field.label}
                  editable={!busy}
                  value={context[field.key]}
                  onChangeText={(value) => updateContext(field.key, value)}
                  style={styles.contextInput}
                  placeholder={field.placeholder}
                  placeholderTextColor="#93A095"
                  maxLength={field.maxLength}
                  autoCapitalize="words"
                />
              </View>
            ))}
          </View>
        )}

        {!!error && <Text accessibilityRole="alert" style={styles.error}>{error}</Text>}

        <TouchableOpacity
          accessibilityRole="button"
          style={[styles.askButton, (busy || voiceBusy || !question.trim()) && styles.askButtonDisabled]}
          onPress={ask}
          disabled={busy || voiceBusy || !question.trim()}
        >
          {busy ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.askButtonText}>Find grounded advice  →</Text>}
        </TouchableOpacity>
      </View>
    </>
  );

  return (
    <ScrollView ref={scroll} style={styles.page} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      {savedEntry ? (
        <View>
          <View style={styles.savedActions}>
            <TouchableOpacity accessibilityRole="button" style={styles.historyButton} onPress={() => showSaved(null)}>
              <Text style={styles.historyLink}>‹ Back to Ask</Text>
            </TouchableOpacity>
            <TouchableOpacity accessibilityRole="button" style={styles.historyButton} onPress={reuseQuestion}>
              <Text style={styles.historyLink}>Use question</Text>
            </TouchableOpacity>
          </View>
          <Text style={styles.eyebrow}>SAVED ANSWER</Text>
          <Text accessibilityRole="header" style={styles.savedQuestion}>{savedEntry.question}</Text>
          <Text style={styles.savedDate}>{entryDetails(savedEntry)}</Text>
          {!!error && <Text accessibilityRole="alert" style={styles.error}>{error}</Text>}
        </View>
      ) : form}

      {busy && (
        <View style={styles.waitCard}>
          <ActivityIndicator color={COLORS.green} />
          <Text style={styles.waitTitle}>Checking trusted sources</Text>
          <Text style={styles.waitText}>Matching your question with the agricultural knowledge base…</Text>
        </View>
      )}

      {!!response && !busy && (
        <View style={styles.results}>
          <View style={[styles.answerCard, response.needsMoreContext && styles.cautionCard]}>
            <View style={styles.answerHeader}>
              <View style={styles.answerBadge}><Text style={styles.answerBadgeText}>{response.needsMoreContext ? 'EVIDENCE LIMITED' : 'ADVISORY'}</Text></View>
              <TouchableOpacity accessibilityRole="button" onPress={toggleSpeech} disabled={voiceBusy}
                style={[styles.speakButton, voiceBusy && styles.askButtonDisabled]}>
                <Text style={styles.speakIcon}>{speaking ? '■' : '◖'}</Text>
                <Text style={styles.speakText}>{speaking ? 'Stop' : 'Read aloud'}</Text>
              </TouchableOpacity>
            </View>
            {!!playbackError && <Text accessibilityRole="alert" style={styles.limitationText}>{playbackError}</Text>}
            <Text style={styles.answerText}>{response.answer}</Text>
            {response.needsMoreContext && (
              <Text style={styles.limitationText}>The available sources did not provide enough evidence for a specific recommendation. Add more crop details or consult a local agriculture officer before taking action.</Text>
            )}
          </View>

          {!!confidence && (
            <View style={styles.confidenceCard}>
              <View style={styles.confidenceTop}>
                <View>
                  <Text style={styles.sectionLabel}>RETRIEVAL CONFIDENCE</Text>
                  <Text style={styles.confidenceLevel}>{confidence.level} match</Text>
                </View>
                <Text style={styles.confidenceScore}>{Math.round(confidence.score * 100)}%</Text>
              </View>
              <View style={styles.meterTrack}><View style={[styles.meterFill, { width: `${Math.max(0, Math.min(100, confidence.score * 100))}%` }]} /></View>
              <Text style={styles.confidenceBasis}>{confidence.basis}</Text>
            </View>
          )}

          {!!response.whyThisAdvice && (
            <View style={styles.whyCard}>
              <View style={styles.whyIcon}><Text style={styles.whyGlyph}>i</Text></View>
              <View style={styles.whyCopy}>
                <Text style={styles.whyTitle}>Why this advice?</Text>
                <Text style={styles.whyText}>{response.whyThisAdvice}</Text>
              </View>
            </View>
          )}

          <View style={styles.sourcesHeading}>
            <View>
              <Text style={styles.resultsTitle}>Sources used</Text>
              <Text style={styles.resultsSubtitle}>Passages that support this answer</Text>
            </View>
            <Text style={styles.sourceCount}>{response.citations?.length || 0}</Text>
          </View>
          {response.citations?.length ? (
            <View style={styles.sourceList}>
              {response.citations.map((citation, index) => (
                <View key={`${citation.sourceId || citation.title}-${index}`} style={styles.sourceCard}>
                  <View style={styles.sourceNumber}><Text style={styles.sourceNumberText}>{index + 1}</Text></View>
                  <View style={styles.sourceCopy}>
                    <Text style={styles.sourceOrganization}>{citation.organization || 'Agricultural source'}{citation.page ? ` · p. ${citation.page}` : ''}</Text>
                    <Text style={styles.sourceTitle}>{citation.title || 'Untitled document'}</Text>
                    {!!citation.excerpt && <Text style={styles.excerpt} numberOfLines={4}>
                      {citation.summary ? `Source summary · ${citation.excerpt}` : `“${citation.excerpt}”`}
                    </Text>}
                    {!!citation.url && (
                      <TouchableOpacity onPress={() => openSource(citation.url)} accessibilityRole="link">
                        <Text style={styles.sourceLink}>View source ↗</Text>
                      </TouchableOpacity>
                    )}
                  </View>
                </View>
              ))}
            </View>
          ) : (
            <View style={styles.noSources}><Text style={styles.noSourcesText}>No supporting citations were returned for this answer.</Text></View>
          )}
          <Text style={styles.disclaimer}>Use this as guidance, confirm the issue in the field, and follow local agricultural advice for treatment decisions.</Text>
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
  if (code === 'language-not-supported') return 'English offline speech recognition is not available on this device. You can type your question.';
  if (code === 'service-not-allowed') return 'The device speech recognition service is unavailable. You can type your question.';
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
  languagePill: { color: COLORS.green, fontSize: 9, fontWeight: '800', letterSpacing: 0.6, backgroundColor: COLORS.paleGreen, borderRadius: 9, paddingHorizontal: 8, paddingVertical: 5 },
  questionInput: { minHeight: 125, borderRadius: 13, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', padding: 13, color: COLORS.ink, fontSize: 14, lineHeight: 21 },
  characterCount: { color: '#8A988D', fontSize: 10, textAlign: 'right', marginTop: 6 },
  inputFooter: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginTop: 5 },
  voiceButton: { minHeight: 34, borderRadius: 10, borderWidth: 1, borderColor: '#B8D0B7', paddingHorizontal: 11, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center' },
  voiceButtonActive: { borderColor: COLORS.error, backgroundColor: '#FBEAE6' },
  voiceButtonText: { color: COLORS.green, fontSize: 10, fontWeight: '800' },
  voiceButtonTextActive: { color: COLORS.error },
  voiceStatus: { color: COLORS.green, fontSize: 10, lineHeight: 15, marginTop: 5 },
  modelButton: { alignSelf: 'flex-start', minHeight: 34, borderRadius: 10, borderWidth: 1, borderColor: '#D6C390', paddingHorizontal: 10, marginTop: 7, justifyContent: 'center', backgroundColor: '#FFF9E8' },
  modelButtonText: { color: '#705D2E', fontSize: 9, fontWeight: '800' },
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
  answerBadge: { alignSelf: 'flex-start', borderWidth: 1, borderColor: '#77917C', borderRadius: 9, paddingHorizontal: 9, paddingVertical: 5 },
  answerBadgeText: { color: '#D6E8D4', fontSize: 9, fontWeight: '800', letterSpacing: 0.8 },
  speakButton: { flexDirection: 'row', alignItems: 'center', gap: 6, paddingVertical: 5, paddingHorizontal: 8 },
  speakIcon: { color: '#D6E8D4', fontSize: 14 },
  speakText: { color: '#D6E8D4', fontSize: 11, fontWeight: '700' },
  answerText: { color: COLORS.white, fontSize: 15, lineHeight: 23 },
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
