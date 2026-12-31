import { LanguagePicker, useLanguage } from '../i18n/Language';
import { languageCode } from '../i18n/messages.mjs';
import React, { useEffect, useState } from 'react';
import {
  ActivityIndicator,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from 'react-native';
import { apiRequest } from '../api/client';

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', error: '#A33A2B', paleGreen: '#E7F1E6' };

export default function ProfileScreen({ token, onSignOut, onProfileUpdated }) {
  const { language, t } = useLanguage();
  const [preferredLanguage, setPreferredLanguage] = useState(language);
  const [profile, setProfile] = useState(null);
  const [name, setName] = useState('');
  const [district, setDistrict] = useState('');
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState('');
  const [saved, setSaved] = useState(false);
  const [reloadIndex, setReloadIndex] = useState(0);

  useEffect(() => {
    let active = true;
    setLoading(true);
    setError('');
    apiRequest('/api/v1/farmers/me', { token })
      .then((result) => {
        if (!active) return;
        setProfile(result);
        setPreferredLanguage(languageCode(result.preferredLanguage));
        setName(result.name || '');
        setDistrict(result.district || '');
      })
      .catch((requestError) => {
        if (active) setError(requestError.message || 'Could not load your profile.');
      })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [token, reloadIndex]);

  async function save() {
    if (!name.trim()) {
      setError('Your name cannot be empty.');
      return;
    }
    setSaving(true);
    setError('');
    setSaved(false);
    try {
      const updated = await apiRequest('/api/v1/farmers/me', {
        token,
        method: 'PATCH',
        body: JSON.stringify({ name: name.trim(), district: district.trim(), preferredLanguage }),
      });
      setProfile(updated);
      setName(updated.name || '');
      setDistrict(updated.district || '');
      setSaved(true);
      await onProfileUpdated(updated);
    } catch (requestError) {
      setError(requestError.message || 'Could not save your profile.');
    } finally {
      setSaving(false);
    }
  }

  return (
    <ScrollView style={styles.page} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      <Text style={styles.eyebrow}>{t('YOUR ACCOUNT')}</Text>
      <Text style={styles.heading}>{t('Profile')}</Text>
      <Text style={styles.subtitle}>{t('Keep your farm details up to date.')}</Text>

      {loading ? (
        <View style={styles.loading}><ActivityIndicator color={COLORS.green} /><Text style={styles.loadingText}>{t('Loading profile…')}</Text></View>
      ) : !profile ? (
        <View style={styles.unavailable}>
          <Text style={styles.unavailableTitle}>{t('Profile unavailable')}</Text>
          <Text style={styles.helper}>{t(error)}</Text>
          <TouchableOpacity style={styles.retryButton} onPress={() => setReloadIndex((index) => index + 1)} accessibilityRole="button">
            <Text style={styles.retryText}>{t('Try again')}</Text>
          </TouchableOpacity>
        </View>
      ) : (
        <View style={styles.card}>
          <View style={styles.avatar}><Text style={styles.avatarText}>{(profile.name || 'F')[0].toUpperCase()}</Text></View>
          <Text style={styles.fieldLabel}>{t('Name')}</Text>
          <TextInput accessibilityLabel={t('Name')} style={styles.input} value={name} maxLength={100} editable={!saving}
            onChangeText={(text) => { setName(text); setSaved(false); }} autoCapitalize="words" placeholder={t('Your name')} placeholderTextColor="#93A095" />

          <Text style={styles.fieldLabel}>{t('Phone number')}</Text>
          <TextInput accessibilityLabel={t('Phone number')} style={[styles.input, styles.readOnly]} value={profile.phone || ''} editable={false} />
          <Text style={styles.helper}>{t('Your phone number is used to sign in.')}</Text>

          <Text style={styles.fieldLabel}>{t('District')}</Text>
          <TextInput accessibilityLabel={t('District')} style={styles.input} value={district} maxLength={100} editable={!saving}
            onChangeText={(text) => { setDistrict(text); setSaved(false); }} autoCapitalize="words" placeholder={t('Add your district')} placeholderTextColor="#93A095" />

          <Text style={styles.fieldLabel}>{t('Language')}</Text>
          <LanguagePicker value={preferredLanguage} disabled={saving}
            onChange={code => { setPreferredLanguage(code); setSaved(false); }} />

          {!!error && <Text accessibilityRole="alert" style={styles.error}>{t(error)}</Text>}
          {saved && <Text style={styles.success}>{t('Profile saved.')}</Text>}

          <TouchableOpacity style={[styles.saveButton, saving && styles.disabled]} onPress={save} disabled={saving} accessibilityRole="button">
            {saving ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.saveButtonText}>{t('Save changes')}</Text>}
          </TouchableOpacity>
        </View>
      )}

      <TouchableOpacity style={styles.signOutButton} onPress={onSignOut} accessibilityRole="button">
        <Text style={styles.signOutText}>{t('Sign out')}</Text>
      </TouchableOpacity>
    </ScrollView>
  );
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { paddingHorizontal: 20, paddingTop: 26, paddingBottom: 30 },
  eyebrow: { color: COLORS.green, fontSize: 10, fontWeight: '800', letterSpacing: 1.4 },
  heading: { color: COLORS.ink, fontSize: 29, fontWeight: '800', marginTop: 7 },
  subtitle: { color: COLORS.muted, fontSize: 13, marginTop: 4, marginBottom: 21 },
  card: { backgroundColor: COLORS.white, borderRadius: 20, borderWidth: 1, borderColor: COLORS.line, padding: 18 },
  avatar: { height: 56, width: 56, borderRadius: 19, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center', marginBottom: 20 },
  avatarText: { color: COLORS.green, fontSize: 22, fontWeight: '800' },
  fieldLabel: { color: COLORS.ink, fontSize: 12, fontWeight: '800', marginBottom: 7, marginTop: 13 },
  input: { minHeight: 48, borderRadius: 12, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', paddingHorizontal: 13, color: COLORS.ink, fontSize: 14, justifyContent: 'center' },
  readOnly: { color: '#839186', backgroundColor: '#F0F3EE' },
  helper: { color: COLORS.muted, fontSize: 11, lineHeight: 17, marginTop: 5 },
  error: { color: COLORS.error, fontSize: 12, marginTop: 13, lineHeight: 17 },
  success: { color: COLORS.green, fontSize: 12, marginTop: 13, fontWeight: '700' },
  saveButton: { minHeight: 49, borderRadius: 13, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center', marginTop: 20 },
  disabled: { opacity: 0.68 },
  saveButtonText: { color: COLORS.white, fontSize: 14, fontWeight: '800' },
  signOutButton: { marginTop: 19, minHeight: 48, borderRadius: 13, alignItems: 'center', justifyContent: 'center', borderWidth: 1, borderColor: '#E4CFCB', backgroundColor: '#FFF9F7' },
  signOutText: { color: '#9C4235', fontSize: 13, fontWeight: '800' },
  loading: { minHeight: 150, backgroundColor: COLORS.white, borderRadius: 18, borderWidth: 1, borderColor: COLORS.line, justifyContent: 'center', alignItems: 'center' },
  loadingText: { color: COLORS.muted, fontSize: 12, marginTop: 10 },
  unavailable: { minHeight: 150, backgroundColor: COLORS.white, borderRadius: 18, borderWidth: 1, borderColor: COLORS.line, justifyContent: 'center', alignItems: 'center', padding: 18 },
  unavailableTitle: { color: COLORS.ink, fontSize: 15, fontWeight: '800' },
  retryButton: { paddingHorizontal: 16, paddingVertical: 9, backgroundColor: COLORS.paleGreen, borderRadius: 11, marginTop: 12 },
  retryText: { color: COLORS.green, fontWeight: '800', fontSize: 12 },
});
