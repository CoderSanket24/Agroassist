import { LanguageContext } from './src/i18n/Language';
import { translate, languageCode } from './src/i18n/messages.mjs';
import React, { useEffect, useMemo, useState } from 'react';
import {
  ActivityIndicator,
  StatusBar,
  StyleSheet,
  Text,
  TouchableOpacity,
  View,
} from 'react-native';
import { SafeAreaProvider, SafeAreaView } from 'react-native-safe-area-context';
import * as SecureStore from 'expo-secure-store';
import { createAdvisoryHistory } from './src/advisory/history.mjs';
import AuthScreen from './src/screens/AuthScreen';
import AdvisoryScreen from './src/screens/AdvisoryScreen';
import DashboardScreen from './src/screens/DashboardScreen';
import DiseaseScreen from './src/screens/DiseaseScreen';
import ProfileScreen from './src/screens/ProfileScreen';
import WeatherScreen from './src/screens/WeatherScreen';
import { clearSession, loadSession, saveSession } from './src/auth/session';

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF' };

export default function App() {
  return (
    <SafeAreaProvider>
      <AppContent />
    </SafeAreaProvider>
  );
}

function AppContent() {
  const [session, setSession] = useState(null);
  const [booting, setBooting] = useState(true);
  const [tab, setTab] = useState('home');
  const [sessionError, setSessionError] = useState('');
  const [startLanguage, setStartLanguage] = useState('en');
  const language = session ? languageCode(session.preferredLanguage) : startLanguage;
  const t = message => translate(language, message);
  const farmerId = session?.farmerId;
  const history = useMemo(() => farmerId ? createAdvisoryHistory(SecureStore, farmerId) : null, [farmerId]);

  useEffect(() => {
    let active = true;
    loadSession()
      .then((storedSession) => { if (active) setSession(storedSession); })
      .catch(() => { if (active) setSessionError('Could not restore your saved sign-in. Please sign in again.'); })
      .finally(() => { if (active) setBooting(false); });
    return () => { active = false; };
  }, []);

  async function acceptAuthentication(authResponse) {
    const nextSession = {
      farmerId: authResponse.farmerId,
      name: authResponse.name,
      preferredLanguage: languageCode(authResponse.preferredLanguage ?? startLanguage),
      accessToken: authResponse.accessToken,
      tokenType: authResponse.tokenType || 'Bearer',
    };
    await saveSession(nextSession);
    setSession(nextSession);
    setSessionError('');
    setTab('home');
  }

  async function signOut() {
    await clearSession().catch(() => {});
    setStartLanguage(language);
    setSession(null);
    setTab('home');
  }

  async function updateProfile(profile) {
    if (!session) return;
    const updated = { ...session, name: profile.name, preferredLanguage: languageCode(profile.preferredLanguage) };
    setSession(updated);
    await saveSession(updated).catch(() => {});
  }

  if (booting) {
    return (
      <SafeAreaView style={styles.loadingPage}>
        <StatusBar barStyle="dark-content" backgroundColor={COLORS.paper} />
        <ActivityIndicator color={COLORS.green} size="large" />
        <Text style={styles.loadingText}>{t('Preparing your farm space…')}</Text>
      </SafeAreaView>
    );
  }

  if (!session) {
    return (
      <SafeAreaView style={styles.authPage}>
        <StatusBar barStyle="dark-content" backgroundColor={COLORS.paper} />
        {!!sessionError && <Text accessibilityRole="alert" style={styles.sessionError}>{t(sessionError)}</Text>}
        <LanguageContext.Provider value={language}>
          <AuthScreen onAuthenticated={acceptAuthentication} onLanguageChange={setStartLanguage} />
        </LanguageContext.Provider>
      </SafeAreaView>
    );
  }

  return (
    <SafeAreaView style={styles.appPage}>
      <StatusBar barStyle="dark-content" backgroundColor={COLORS.paper} />
      <LanguageContext.Provider value={language}>
        <View style={styles.screen}>
          {tab === 'home' ? (
            <DashboardScreen token={session.accessToken} fallbackName={session.name} onOpenProfile={() => setTab('profile')} />
          ) : tab === 'advisory' ? (
            <AdvisoryScreen key={farmerId} token={session.accessToken} history={history} />
          ) : tab === 'weather' ? (
            <WeatherScreen token={session.accessToken} />
          ) : tab === 'disease' ? (
            <DiseaseScreen token={session.accessToken} />
          ) : (
            <ProfileScreen token={session.accessToken} onSignOut={signOut} onProfileUpdated={updateProfile} />
          )}
        </View>
        <View style={styles.tabBar}>
          <TabButton label={t('Home')} icon="⌂" active={tab === 'home'} onPress={() => setTab('home')} />
          <TabButton label={t('Ask')} icon="✦" active={tab === 'advisory'} onPress={() => setTab('advisory')} />
          <TabButton label={t('Weather')} icon="☼" active={tab === 'weather'} onPress={() => setTab('weather')} />
          <TabButton label={t('Detect')} icon="❀" active={tab === 'disease'} onPress={() => setTab('disease')} />
          <TabButton label={t('Profile')} icon="◉" active={tab === 'profile'} onPress={() => setTab('profile')} />
        </View>
      </LanguageContext.Provider>
    </SafeAreaView>
  );
}

function TabButton({ label, icon, active, onPress }) {
  return (
    <TouchableOpacity accessibilityRole="button" accessibilityState={{ selected: active }} style={styles.tabButton} onPress={onPress}>
      <Text style={[styles.tabIcon, active && styles.tabActive]}>{icon}</Text>
      <Text style={[styles.tabLabel, active && styles.tabActive]}>{label}</Text>
    </TouchableOpacity>
  );
}

const styles = StyleSheet.create({
  appPage: { flex: 1, backgroundColor: COLORS.paper },
  authPage: { flex: 1, backgroundColor: COLORS.paper },
  screen: { flex: 1 },
  tabBar: { minHeight: 62, borderTopWidth: 1, borderTopColor: COLORS.line, backgroundColor: COLORS.white, flexDirection: 'row', justifyContent: 'space-around', alignItems: 'center', paddingBottom: 2 },
  tabButton: { flex: 1, alignItems: 'center', justifyContent: 'center', paddingVertical: 7 },
  tabIcon: { color: COLORS.muted, fontSize: 20, lineHeight: 22 },
  tabLabel: { color: COLORS.muted, fontSize: 10, fontWeight: '700', marginTop: 2 },
  tabActive: { color: COLORS.green },
  loadingPage: { flex: 1, backgroundColor: COLORS.paper, alignItems: 'center', justifyContent: 'center' },
  loadingText: { color: COLORS.muted, fontSize: 13, marginTop: 13 },
  sessionError: { color: '#9C4235', backgroundColor: '#FFF0EC', marginHorizontal: 20, marginTop: 12, padding: 11, borderRadius: 10, fontSize: 12 },
});
