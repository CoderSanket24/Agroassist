import { LanguagePicker, useLanguage } from '../i18n/Language';
import { languageCode } from '../i18n/messages.mjs';
import React, { useState } from 'react';
import {
  ActivityIndicator,
  KeyboardAvoidingView,
  Platform,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  TouchableOpacity,
  View,
} from 'react-native';
import { apiRequest } from '../api/client';

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', error: '#A33A2B' };

export default function AuthScreen({ onAuthenticated, onLanguageChange }) {
  const { language, t } = useLanguage();
  // A default displayed language must not overwrite an existing account preference.
  const [selectedLanguage, setSelectedLanguage] = useState(undefined);
  const [mode, setMode] = useState('login');
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [password, setPassword] = useState('');
  const [district, setDistrict] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const isRegistering = mode === 'register';

  async function submit() {
    setError('');
    const normalizedPhone = phone.replace(/[\s()-]/g, '');
    if (!/^\+?[1-9]\d{9,14}$/.test(normalizedPhone)) {
      setError('Enter a phone number with 10 to 15 digits.');
      return;
    }
    if (password.length < 10 || password.length > 72) {
      setError('Password must be between 10 and 72 characters.');
      return;
    }
    if (isRegistering && !name.trim()) {
      setError('Enter your name to create an account.');
      return;
    }

    setBusy(true);
    try {
      const payload = isRegistering
        ? { name: name.trim(), phone: normalizedPhone, password, district: district.trim() || null, preferredLanguage: languageCode(language) }
        : { phone: normalizedPhone, password, preferredLanguage: selectedLanguage };
      const result = await apiRequest(isRegistering ? '/api/v1/auth/register' : '/api/v1/auth/login', {
        method: 'POST',
        body: JSON.stringify(payload),
      });
      await onAuthenticated(result);
    } catch (requestError) {
      setError(requestError.message || 'Sign-in failed. Try again.');
    } finally {
      setBusy(false);
    }
  }

  function switchMode() {
    setError('');
    setMode(isRegistering ? 'login' : 'register');
  }

  return (
    <KeyboardAvoidingView style={styles.page} behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        <View style={styles.brandRow}>
          <View style={styles.brandMark}><Text style={styles.brandLeaf}>✳</Text></View>
          <Text style={styles.brandName}>Agroassist</Text>
        </View>

        <LanguagePicker value={language} disabled={busy} onChange={code => {
          setSelectedLanguage(code);
          onLanguageChange(code);
        }} />
        <View style={styles.hero}>
          <Text style={styles.eyebrow}>{t('YOUR FARM, BETTER SUPPORTED')}</Text>
          <Text style={styles.heading}>{isRegistering ? t('Let’s get your farm started.') : t('Good to have you back.')}</Text>
          <Text style={styles.subtitle}>
            {isRegistering
              ? t('Create a local account to keep your farming tools and activity together.')
              : t('Sign in to see your farm dashboard and recent activity.')}
          </Text>
        </View>

        <View style={styles.formCard}>
          {isRegistering && <Field label={t('Your name')} value={name} onChangeText={setName} placeholder={t('e.g. Anil Patil')} autoCapitalize="words" />}
          <Field label={t('Phone number')} value={phone} onChangeText={setPhone} placeholder="+91 98765 43210" keyboardType="phone-pad" autoComplete="tel" />
          <Field
            label={t('Password')}
            value={password}
            onChangeText={setPassword}
            placeholder={t('At least 10 characters')}
            secureTextEntry
            autoComplete={isRegistering ? 'new-password' : 'current-password'}
          />
          {isRegistering && <Field label={t('District (optional)')} value={district} onChangeText={setDistrict} placeholder={t('e.g. Nashik')} autoCapitalize="words" />}

          {!!error && <Text accessibilityRole="alert" style={styles.error}>{t(error)}</Text>}

          <TouchableOpacity accessibilityRole="button" style={[styles.primaryButton, busy && styles.disabledButton]} onPress={submit} disabled={busy}>
            {busy ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.primaryButtonText}>{isRegistering ? t('Create account') : t('Sign in')}</Text>}
          </TouchableOpacity>

          <View style={styles.switchRow}>
            <Text style={styles.switchText}>{isRegistering ? t('Already have an account?') : t('New to Agroassist?')}</Text>
            <TouchableOpacity onPress={switchMode} disabled={busy} accessibilityRole="button">
              <Text style={styles.switchAction}>{isRegistering ? ' ' + t('Sign in') : ' ' + t('Create account')}</Text>
            </TouchableOpacity>
          </View>
        </View>

        <Text style={styles.footer}>{t('Built for local farm decisions, one useful step at a time.')}</Text>
      </ScrollView>
    </KeyboardAvoidingView>
  );
}

function Field({ label, ...inputProps }) {
  return (
    <View style={styles.fieldGroup}>
      <Text style={styles.label}>{label}</Text>
      <TextInput
        {...inputProps}
        style={styles.input}
        placeholderTextColor="#93A095"
        autoCapitalize={inputProps.autoCapitalize || 'none'}
        autoCorrect={false}
        returnKeyType="next"
      />
    </View>
  );
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { flexGrow: 1, justifyContent: 'center', paddingHorizontal: 24, paddingTop: 34, paddingBottom: 28 },
  brandRow: { flexDirection: 'row', alignItems: 'center', marginBottom: 38 },
  brandMark: { width: 38, height: 38, borderRadius: 13, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center', marginRight: 10 },
  brandLeaf: { color: COLORS.white, fontSize: 23, fontWeight: '700' },
  brandName: { color: COLORS.ink, fontSize: 20, fontWeight: '800', letterSpacing: -0.3 },
  hero: { marginBottom: 25 },
  eyebrow: { color: COLORS.green, fontSize: 11, fontWeight: '800', letterSpacing: 1.5, marginBottom: 12 },
  heading: { color: COLORS.ink, fontSize: 33, lineHeight: 39, fontWeight: '800', letterSpacing: -0.8, maxWidth: 340 },
  subtitle: { color: COLORS.muted, fontSize: 15, lineHeight: 23, marginTop: 11, maxWidth: 340 },
  formCard: { backgroundColor: COLORS.white, borderRadius: 22, padding: 20, borderWidth: 1, borderColor: COLORS.line },
  fieldGroup: { marginBottom: 16 },
  label: { color: COLORS.ink, fontSize: 13, fontWeight: '700', marginBottom: 8 },
  input: { minHeight: 51, borderRadius: 13, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', paddingHorizontal: 14, color: COLORS.ink, fontSize: 15 },
  error: { color: COLORS.error, fontSize: 13, lineHeight: 19, marginBottom: 14 },
  primaryButton: { minHeight: 52, borderRadius: 14, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center', marginTop: 3 },
  disabledButton: { opacity: 0.68 },
  primaryButtonText: { color: COLORS.white, fontSize: 15, fontWeight: '800' },
  switchRow: { flexDirection: 'row', justifyContent: 'center', alignItems: 'center', marginTop: 18 },
  switchText: { color: COLORS.muted, fontSize: 13 },
  switchAction: { color: COLORS.green, fontSize: 13, fontWeight: '800' },
  footer: { color: COLORS.muted, textAlign: 'center', fontSize: 12, marginTop: 26 },
});
