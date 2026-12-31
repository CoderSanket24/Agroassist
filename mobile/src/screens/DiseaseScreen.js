import { useLanguage } from '../i18n/Language';
import React, { useState } from 'react';
import * as ImagePicker from 'expo-image-picker';
import {
  ActivityIndicator,
  Image,
  Linking,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from 'react-native';
import { apiRequest } from '../api/client';
import { plainText } from '../advisory/plainText.mjs';

const MAX_IMAGE_BYTES = 10 * 1024 * 1024;
const CROPS = [
  'apple', 'banana', 'blueberry', 'cauliflower', 'cherry', 'chilli', 'corn',
  'grape', 'groundnut', 'orange', 'peach', 'pepper', 'potato', 'radish',
  'raspberry', 'soybean', 'squash', 'strawberry', 'tomato',
];
const CONTEXT_FIELDS = [
  { key: 'growthStage', label: 'Growth stage', placeholder: 'e.g. flowering', maxLength: 80 },
  { key: 'season', label: 'Season', placeholder: 'e.g. kharif', maxLength: 40 },
  { key: 'district', label: 'District', placeholder: 'e.g. Nashik', maxLength: 100 },
];
const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', paleGreen: '#E7F1E6', amber: '#F5E8C9', error: '#A33A2B' };

export default function DiseaseScreen({ token }) {
  const { language, t } = useLanguage();
  const [image, setImage] = useState(null);
  const [crop, setCrop] = useState('');
  const [context, setContext] = useState({ growthStage: '', season: '', district: '' });
  const [showContext, setShowContext] = useState(false);
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [choosing, setChoosing] = useState(false);
  const [error, setError] = useState('');

  async function chooseImage(source) {
    setError('');
    setChoosing(true);
    try {
      let selection;
      if (source === 'camera') {
        const permission = await ImagePicker.requestCameraPermissionsAsync();
        if (permission.status !== 'granted') {
          throw new Error('Camera access was not granted. Choose a photo from your library instead.');
        }
        selection = await ImagePicker.launchCameraAsync({
          mediaTypes: ['images'],
          allowsEditing: true,
          aspect: [4, 3],
          quality: 0.8,
        });
      } else {
        selection = await ImagePicker.launchImageLibraryAsync({
          mediaTypes: ['images'],
          allowsEditing: true,
          aspect: [4, 3],
          quality: 0.8,
        });
      }

      if (selection.canceled || !selection.assets || !selection.assets[0]) return;
      const asset = selection.assets[0];
      if (asset.fileSize && asset.fileSize > MAX_IMAGE_BYTES) {
        throw new Error('This image is larger than 10 MB. Choose a smaller image and try again.');
      }
      const mimeType = resolveMimeType(asset);
      if (!mimeType) {
        throw new Error('Use a JPEG, PNG, or WebP image. This image format is not supported.');
      }
      setImage({
        uri: asset.uri,
        name: asset.fileName || fileNameForType(mimeType),
        type: mimeType,
        fileSize: asset.fileSize,
      });
      setResult(null);
    } catch (pickerError) {
      setError(pickerError.message || 'Could not open the image. Please try again.');
    } finally {
      setChoosing(false);
    }
  }

  async function analyze() {
    if (!image) {
      setError('Take a leaf photo or choose one from your library.');
      return;
    }
    if (!crop) {
      setError('Select the crop shown in the photo.');
      return;
    }

    setBusy(true);
    setError('');
    setResult(null);
    const formData = new FormData();
    formData.append('image', { uri: image.uri, name: image.name, type: image.type });
    formData.append('crop', crop);
    formData.append('language', language);
    Object.entries(context).forEach(([key, value]) => {
      if (value.trim()) formData.append(key, value.trim());
    });

    try {
      const response = await apiRequest('/api/v1/disease/detections', {
        token,
        method: 'POST',
        body: formData,
      });
      setResult(response);
    } catch (requestError) {
      setError(requestError.message || 'The leaf image could not be analyzed. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  async function openSource(url) {
    if (!/^https?:\/\//i.test(url || '')) return;
    try {
      await Linking.openURL(url);
    } catch {
      setError('This source link could not be opened on the device.');
    }
  }

  function updateContext(key, value) {
    setContext((current) => ({ ...current, [key]: value }));
    setResult(null);
  }

  return (
    <ScrollView style={styles.page} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      <Text style={styles.eyebrow}>{t('LEAF IMAGE SCREENING')}</Text>
      <Text style={styles.heading}>{t('Check a crop')}</Text>
      <Text style={styles.subtitle}>{t('Share a clear leaf photo to screen for common crop diseases and find source-supported guidance.')}</Text>

      <View style={styles.formCard}>
        <Text style={styles.label}>{t('1. Add a leaf photo')}</Text>
        {image ? (
          <View style={styles.previewCard}>
            <Image source={{ uri: image.uri }} style={styles.preview} resizeMode="cover" accessibilityLabel={t('Selected crop leaf photo')} />
            <View style={styles.previewDetails}>
              <Text style={styles.previewTitle}>{t('Photo ready')}</Text>
              <Text style={styles.previewMeta}>{image.name}{image.fileSize ? ' · ' + formatFileSize(image.fileSize) : ''}</Text>
              <TouchableOpacity accessibilityRole="button" onPress={() => { setImage(null); setResult(null); }}>
                <Text style={styles.removePhoto}>{t('Remove photo')}</Text>
              </TouchableOpacity>
            </View>
          </View>
        ) : (
          <View style={styles.photoPlaceholder}>
            <Text style={styles.photoGlyph}>❀</Text>
            <Text style={styles.photoTitle}>{t('Photograph one affected leaf')}</Text>
            <Text style={styles.photoHint}>{t('Use good light and keep the leaf in focus. Maximum image size: 10 MB.')}</Text>
          </View>
        )}
        <View style={styles.photoActions}>
          <TouchableOpacity
            accessibilityRole="button"
            style={[styles.secondaryButton, (choosing || busy) && styles.buttonDisabled]}
            onPress={() => chooseImage('library')}
            disabled={choosing || busy}
          >
            <Text style={styles.secondaryButtonText}>{t('Choose photo')}</Text>
          </TouchableOpacity>
          <TouchableOpacity
            accessibilityRole="button"
            style={[styles.secondaryButton, (choosing || busy) && styles.buttonDisabled]}
            onPress={() => chooseImage('camera')}
            disabled={choosing || busy}
          >
            <Text style={styles.secondaryButtonText}>{t('Take photo')}</Text>
          </TouchableOpacity>
        </View>
        {choosing && <ActivityIndicator color={COLORS.green} style={styles.pickerSpinner} />}

        <View style={styles.cropSection}>
          <Text style={styles.label}>{t('2. Select the crop')}</Text>
          <Text style={styles.fieldHint}>{t('Choose the crop shown in the photo. This helps select the right vision model.')}</Text>
          <View style={styles.cropGrid}>
            {CROPS.map((option) => (
              <TouchableOpacity
                key={option}
                accessibilityRole="button"
                accessibilityState={{ selected: crop === option }}
                style={[styles.cropChip, crop === option && styles.cropChipSelected]}
                onPress={() => { setCrop(option); setResult(null); }}
              >
                <Text style={[styles.cropChipText, crop === option && styles.cropChipTextSelected]}>{t(titleCase(option))}</Text>
              </TouchableOpacity>
            ))}
          </View>
        </View>

        <TouchableOpacity
          accessibilityRole="button"
          accessibilityState={{ expanded: showContext }}
          style={styles.contextToggle}
          onPress={() => setShowContext((visible) => !visible)}
        >
          <View style={styles.contextCopy}>
            <Text style={styles.contextTitle}>{t('Add more farm context')}{' '}<Text style={styles.optional}>{t('(optional)')}</Text></Text>
            <Text style={styles.contextHint}>{t('Growth stage, season, and district can help tailor management advice.')}</Text>
          </View>
          <Text style={styles.contextChevron}>{showContext ? '⌃' : '⌄'}</Text>
        </TouchableOpacity>
        {showContext && (
          <View style={styles.contextFields}>
            {CONTEXT_FIELDS.map((field) => (
              <View key={field.key} style={styles.contextField}>
                <Text style={styles.fieldLabel}>{t(field.label)}</Text>
                <TextInput
                  accessibilityLabel={t(field.label)}
                  value={context[field.key]}
                  onChangeText={(value) => updateContext(field.key, value)}
                  style={styles.input}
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
          style={[styles.analyzeButton, (!image || !crop || busy || choosing) && styles.buttonDisabled]}
          onPress={analyze}
          disabled={!image || !crop || busy || choosing}
        >
          {busy ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.analyzeButtonText}>{t('Screen leaf for disease  →')}</Text>}
        </TouchableOpacity>
      </View>

      {busy && (
        <View style={styles.loadingCard}>
          <ActivityIndicator color={COLORS.green} />
          <Text style={styles.loadingTitle}>{t('Examining the leaf')}</Text>
          <Text style={styles.loadingHint}>{t('Checking the image and looking for relevant management guidance…')}</Text>
        </View>
      )}
      {!!result && !busy && <DetectionResult result={result} onOpenSource={openSource} />}
      <Text style={styles.disclaimer}>{t('This is an AI screening result, not a confirmed diagnosis. Check the plant in the field and consult a local agriculture officer before treatment.')}</Text>
    </ScrollView>
  );
}

function DetectionResult({ result, onOpenSource }) {
  const { language, t } = useLanguage();
  const disease = result.disease;
  const advice = result.advice;
  const isHealthy = result.status === 'healthy';
  const notDetected = result.status === 'not_detected';
  const statusTitle = isHealthy ? t('Healthy leaf prediction') : notDetected ? t('No disease detected') : disease ? disease.name : t('Screening result');

  let message = result.message;
  if (language !== 'en') {
    if (notDetected) message = t('Retake a clear photo of one leaf in good light and try again.');
    else if (isHealthy) message = '';
    else message = t('The image suggests a possible disease.');
  }

  return (
    <View style={styles.results}>
      <View style={[styles.detectionCard, isHealthy && styles.healthyCard, notDetected && styles.neutralCard]}>
        <Text style={styles.resultEyebrow}>{t('SCREENING RESULT')} · {t(titleCase(result.crop || ''))}</Text>
        <Text style={styles.resultTitle}>{statusTitle}</Text>
        {!!message && <Text style={styles.resultMessage}>{message}</Text>}
        {!!disease && (
          <View style={styles.modelConfidence}>
            <View style={styles.confidenceHeader}>
              <View>
                <Text style={styles.confidenceLabel}>{t('IMAGE MODEL CONFIDENCE')}</Text>
                <Text style={styles.confidenceDescription}>{t('Signal from the leaf image model')}</Text>
              </View>
              <Text style={styles.confidenceScore}>{Math.round((disease.confidence || 0) * 100)}%</Text>
            </View>
            <View style={styles.meterTrack}>
              <View style={[styles.meterFill, { width: Math.max(0, Math.min(100, (disease.confidence || 0) * 100)) + '%' }]} />
            </View>
          </View>
        )}
      </View>

      {!!advice && (
        <View style={styles.adviceCard}>
          <Text style={styles.adviceEyebrow}>{advice.sourceOnly ? t('RELATED SOURCE') : t('SOURCE-SUPPORTED GUIDANCE')}</Text>
          <Text style={styles.adviceText}>{plainText(advice.answer)}</Text>
          {!!advice.confidence && (
            <View style={styles.adviceConfidence}>
              <Text style={styles.adviceConfidenceTitle}>{t('Evidence retrieval')} · {Math.round(advice.confidence.score * 100)}% · {t(advice.confidence.level)}</Text>
              <Text style={styles.adviceConfidenceBasis}>{advice.confidence.basis}</Text>
            </View>
          )}
          {!!advice.whyThisAdvice && (
            <View style={styles.whyCard}>
              <Text style={styles.whyTitle}>{t('Why this advice?')}</Text>
              <Text style={styles.whyText}>{plainText(advice.whyThisAdvice)}</Text>
            </View>
          )}
          {!!result.adviceMessage && <Text style={styles.adviceNote}>{t(result.adviceMessage)}</Text>}
          {advice.citations && advice.citations.length > 0 && (
            <View style={styles.citations}>
              <Text style={styles.citationsTitle}>{t('Sources')}</Text>
              {advice.citations.map((citation, index) => (
                <View key={String(citation.sourceId || citation.title) + '-' + index} style={styles.citation}>
                  <Text style={styles.citationOrganization}>{citation.organization || t('Agricultural source')}{citation.page ? ' · p. ' + citation.page : ''}</Text>
                  <Text style={styles.citationTitle}>{citation.title || t('Untitled document')}</Text>
                  {!!citation.excerpt && <Text style={styles.citationExcerpt}>
                    {citation.summary ? `${t('Source summary')} · ${citation.excerpt}` : citation.excerpt}
                  </Text>}
                  {!!citation.url && (
                    <TouchableOpacity accessibilityRole="link" onPress={() => onOpenSource(citation.url)}>
                      <Text style={styles.citationLink}>{t('View source ↗')}</Text>
                    </TouchableOpacity>
                  )}
                </View>
              ))}
            </View>
          )}
        </View>
      )}

      {!advice && !!result.adviceMessage && (
        <View style={styles.adviceUnavailable}>
          <Text style={styles.adviceUnavailableTitle}>{t(adviceStatusTitle(result.adviceStatus))}</Text>
          <Text style={styles.adviceUnavailableText}>{t(result.adviceMessage)}</Text>
        </View>
      )}
    </View>
  );
}

function adviceStatusTitle(status) {
  if (status === 'low_confidence') return 'Guidance withheld';
  if (status === 'insufficient_evidence') return 'Not enough source evidence';
  if (status === 'unavailable') return 'Guidance temporarily unavailable';
  return 'Guidance not provided';
}

function resolveMimeType(asset) {
  const mimeType = (asset.mimeType || '').toLowerCase();
  if (['image/jpeg', 'image/png', 'image/webp'].includes(mimeType)) return mimeType;
  const fileName = (asset.fileName || asset.uri || '').toLowerCase();
  if (fileName.endsWith('.jpg') || fileName.endsWith('.jpeg')) return 'image/jpeg';
  if (fileName.endsWith('.png')) return 'image/png';
  if (fileName.endsWith('.webp')) return 'image/webp';
  return null;
}

function fileNameForType(mimeType) {
  if (mimeType === 'image/png') return 'leaf-image.png';
  if (mimeType === 'image/webp') return 'leaf-image.webp';
  return 'leaf-image.jpg';
}

function formatFileSize(bytes) {
  if (bytes < 1024 * 1024) return Math.max(1, Math.round(bytes / 1024)) + ' KB';
  return (bytes / (1024 * 1024)).toFixed(1) + ' MB';
}

function titleCase(value) {
  return value ? value.replace(/[_-]/g, ' ').replace(/\b\w/g, (character) => character.toUpperCase()) : value;
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { paddingHorizontal: 18, paddingTop: 23, paddingBottom: 32 },
  eyebrow: { color: COLORS.green, fontSize: 10, fontWeight: '800', letterSpacing: 1.2 },
  heading: { color: COLORS.ink, fontSize: 29, fontWeight: '800', letterSpacing: -0.5, marginTop: 7 },
  subtitle: { color: COLORS.muted, fontSize: 13, lineHeight: 19, marginTop: 5, marginBottom: 17 },
  formCard: { backgroundColor: COLORS.white, borderRadius: 20, padding: 15, borderWidth: 1, borderColor: COLORS.line },
  label: { color: COLORS.ink, fontSize: 12, fontWeight: '800' },
  previewCard: { flexDirection: 'row', alignItems: 'center', backgroundColor: '#FBFCF9', borderRadius: 15, borderWidth: 1, borderColor: COLORS.line, padding: 8, marginTop: 10 },
  preview: { width: 92, height: 92, borderRadius: 11, backgroundColor: COLORS.paleGreen },
  previewDetails: { flex: 1, paddingHorizontal: 12 },
  previewTitle: { color: COLORS.ink, fontSize: 12, fontWeight: '800' },
  previewMeta: { color: COLORS.muted, fontSize: 9, marginTop: 5 },
  removePhoto: { color: COLORS.error, fontSize: 10, fontWeight: '700', marginTop: 10 },
  photoPlaceholder: { alignItems: 'center', justifyContent: 'center', minHeight: 147, borderRadius: 15, borderWidth: 1, borderColor: '#DCE8DA', borderStyle: 'dashed', backgroundColor: '#FBFCF9', padding: 16, marginTop: 10 },
  photoGlyph: { color: COLORS.green, fontSize: 30 },
  photoTitle: { color: COLORS.ink, fontSize: 12, fontWeight: '800', marginTop: 6 },
  photoHint: { color: COLORS.muted, fontSize: 10, lineHeight: 15, textAlign: 'center', marginTop: 5 },
  photoActions: { flexDirection: 'row', gap: 9, marginTop: 10 },
  secondaryButton: { flex: 1, minHeight: 43, borderRadius: 12, borderWidth: 1, borderColor: '#B8D0B7', backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center' },
  secondaryButtonText: { color: COLORS.green, fontSize: 11, fontWeight: '800' },
  pickerSpinner: { marginTop: 9 },
  cropSection: { borderTopWidth: 1, borderTopColor: '#EDF1EA', paddingTop: 14, marginTop: 15 },
  fieldHint: { color: COLORS.muted, fontSize: 10, lineHeight: 15, marginTop: 4 },
  cropGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 7, marginTop: 11 },
  cropChip: { minHeight: 31, paddingHorizontal: 10, borderRadius: 10, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', alignItems: 'center', justifyContent: 'center' },
  cropChipSelected: { backgroundColor: COLORS.green, borderColor: COLORS.green },
  cropChipText: { color: COLORS.ink, fontSize: 10, fontWeight: '700' },
  cropChipTextSelected: { color: COLORS.white },
  contextToggle: { flexDirection: 'row', alignItems: 'center', paddingTop: 14, marginTop: 13, borderTopWidth: 1, borderTopColor: '#EDF1EA' },
  contextCopy: { flex: 1 },
  contextTitle: { color: COLORS.ink, fontSize: 11, fontWeight: '800' },
  optional: { color: COLORS.muted, fontWeight: '500' },
  contextHint: { color: COLORS.muted, fontSize: 9, lineHeight: 14, marginTop: 3 },
  contextChevron: { color: COLORS.muted, fontSize: 20, paddingHorizontal: 5 },
  contextFields: { marginTop: 12 },
  contextField: { marginBottom: 9 },
  fieldLabel: { color: COLORS.ink, fontSize: 10, fontWeight: '700', marginBottom: 5 },
  input: { minHeight: 42, borderRadius: 11, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', paddingHorizontal: 11, color: COLORS.ink, fontSize: 12 },
  error: { color: COLORS.error, fontSize: 11, lineHeight: 16, marginTop: 12 },
  analyzeButton: { minHeight: 49, borderRadius: 13, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center', marginTop: 15 },
  buttonDisabled: { opacity: 0.68 },
  analyzeButtonText: { color: COLORS.white, fontSize: 13, fontWeight: '800' },
  loadingCard: { alignItems: 'center', backgroundColor: COLORS.white, borderColor: COLORS.line, borderWidth: 1, borderRadius: 17, padding: 21, marginTop: 14 },
  loadingTitle: { color: COLORS.ink, fontSize: 13, fontWeight: '800', marginTop: 11 },
  loadingHint: { color: COLORS.muted, fontSize: 10, lineHeight: 15, textAlign: 'center', marginTop: 5 },
  results: { marginTop: 16 },
  detectionCard: { backgroundColor: COLORS.ink, borderRadius: 19, padding: 16 },
  healthyCard: { backgroundColor: '#285D48' },
  neutralCard: { backgroundColor: '#465548' },
  resultEyebrow: { color: '#C4D7C6', fontSize: 9, fontWeight: '800', letterSpacing: 0.8 },
  resultTitle: { color: COLORS.white, fontSize: 20, fontWeight: '800', marginTop: 7 },
  resultMessage: { color: '#E7F0E7', fontSize: 11, lineHeight: 17, marginTop: 7 },
  modelConfidence: { borderTopWidth: 1, borderTopColor: '#45644E', marginTop: 13, paddingTop: 12 },
  confidenceHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  confidenceLabel: { color: '#C4D7C6', fontSize: 9, fontWeight: '800', letterSpacing: 0.6 },
  confidenceDescription: { color: '#C4D7C6', fontSize: 9, marginTop: 4 },
  confidenceScore: { color: COLORS.white, fontSize: 22, fontWeight: '800' },
  meterTrack: { height: 5, borderRadius: 4, backgroundColor: '#45644E', marginTop: 9, overflow: 'hidden' },
  meterFill: { height: 5, borderRadius: 4, backgroundColor: '#A7D4A7' },
  adviceCard: { backgroundColor: COLORS.white, borderRadius: 18, borderWidth: 1, borderColor: COLORS.line, padding: 15, marginTop: 11 },
  adviceEyebrow: { color: COLORS.green, fontSize: 9, fontWeight: '800', letterSpacing: 0.8 },
  adviceText: { color: COLORS.ink, fontSize: 13, lineHeight: 20, marginTop: 8 },
  adviceConfidence: { borderTopWidth: 1, borderTopColor: '#EDF1EA', marginTop: 12, paddingTop: 10 },
  adviceConfidenceTitle: { color: COLORS.green, fontSize: 10, fontWeight: '800' },
  adviceConfidenceBasis: { color: COLORS.muted, fontSize: 9, lineHeight: 14, marginTop: 4 },
  whyCard: { backgroundColor: '#EFF5EC', borderRadius: 12, padding: 11, marginTop: 11 },
  whyTitle: { color: COLORS.ink, fontSize: 10, fontWeight: '800' },
  whyText: { color: COLORS.muted, fontSize: 10, lineHeight: 15, marginTop: 4 },
  adviceNote: { color: COLORS.muted, fontSize: 9, lineHeight: 14, marginTop: 10 },
  citations: { marginTop: 14, borderTopWidth: 1, borderTopColor: '#EDF1EA', paddingTop: 11 },
  citationsTitle: { color: COLORS.ink, fontSize: 11, fontWeight: '800', marginBottom: 7 },
  citation: { backgroundColor: '#FBFCF9', borderRadius: 11, borderWidth: 1, borderColor: COLORS.line, padding: 10, marginTop: 7 },
  citationOrganization: { color: COLORS.green, fontSize: 8, fontWeight: '800', textTransform: 'uppercase' },
  citationTitle: { color: COLORS.ink, fontSize: 10, lineHeight: 15, fontWeight: '800', marginTop: 3 },
  citationExcerpt: { color: COLORS.muted, fontSize: 9, lineHeight: 14, marginTop: 5 },
  citationLink: { color: COLORS.green, fontSize: 9, fontWeight: '800', marginTop: 6 },
  adviceUnavailable: { backgroundColor: COLORS.amber, borderRadius: 15, padding: 13, marginTop: 11 },
  adviceUnavailableTitle: { color: COLORS.ink, fontSize: 11, fontWeight: '800' },
  adviceUnavailableText: { color: '#645A3A', fontSize: 10, lineHeight: 15, marginTop: 5 },
  disclaimer: { color: '#87948A', fontSize: 9, lineHeight: 14, textAlign: 'center', marginTop: 15 },
});
