import { useLanguage } from '../i18n/Language';
import React, { useCallback, useEffect, useState } from 'react';
import {
  ActivityIndicator,
  RefreshControl,
  ScrollView,
  StyleSheet,
  Text,
  TouchableOpacity,
  View,
} from 'react-native';
import { apiRequest } from '../api/client';

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', paleGreen: '#E7F1E6', amber: '#F5E8C9', blue: '#DFEBE9' };

export default function DashboardScreen({ token, fallbackName, onOpenProfile }) {
  const { t } = useLanguage();
  const [dashboard, setDashboard] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [refreshing, setRefreshing] = useState(false);

  const loadDashboard = useCallback(async (showSpinner = false) => {
    if (showSpinner) setRefreshing(true);
    setError('');
    try {
      setDashboard(await apiRequest('/api/v1/dashboard', { token }));
    } catch (requestError) {
      setError(requestError.message || 'Could not load your dashboard.');
    } finally {
      setLoading(false);
      setRefreshing(false);
    }
  }, [token]);

  useEffect(() => { loadDashboard(); }, [loadDashboard]);

  const farmerName = dashboard?.farmerName || fallbackName || 'Farmer';
  const firstName = farmerName.trim().split(/\s+/)[0];
  const counts = dashboard?.activitySummary;

  return (
    <ScrollView
      style={styles.page}
      contentContainerStyle={styles.content}
      refreshControl={<RefreshControl refreshing={refreshing} onRefresh={() => loadDashboard(true)} tintColor={COLORS.green} />}
    >
      <View style={styles.header}>
        <View style={styles.farmerDetails}>
          <Text style={styles.eyebrow}>{t('AGROASSIST · YOUR FARM SPACE')}</Text>
          <Text style={styles.greeting}>{t('Namaste')}, {firstName}</Text>
          {!!dashboard && <Text style={styles.location}>{dashboard.district || t('Add your district in profile')}</Text>}
        </View>
        <TouchableOpacity accessibilityRole="button" accessibilityLabel={t('Open profile')} style={styles.avatar} onPress={onOpenProfile}>
          <Text style={styles.avatarText}>{firstName?.[0]?.toUpperCase() || 'F'}</Text>
        </TouchableOpacity>
      </View>

      <View style={styles.welcomeCard}>
        <View style={styles.welcomeCopy}>
          <Text style={styles.cardOverline}>{t('YOUR FARM DASHBOARD')}</Text>
          <Text style={styles.welcomeTitle}>{t('A little more clarity for every growing day.')}</Text>
          <Text style={styles.welcomeText}>{t('Ask a farming question, check the forecast or scan a leaf.')}</Text>
        </View>
        <View style={styles.sunBadge}><Text style={styles.sunGlyph}>✳</Text></View>
      </View>

      <View style={styles.sectionHeading}>
        <View>
          <Text style={styles.sectionTitle}>{t('Your activity')}</Text>
          <Text style={styles.sectionSubtitle}>{t('A quick look at how you’ve used Agroassist')}</Text>
        </View>
      </View>

      <View style={styles.statsRow}>
        <StatCard label={t('Advisories')} value={counts?.advisoryCount} icon="✦" tint={COLORS.paleGreen} />
        <StatCard label={t('Weather')} value={counts?.weatherCheckCount} icon="☼" tint={COLORS.amber} />
        <StatCard label={t('Leaf scans')} value={counts?.diseaseDetectionCount} icon="⌕" tint={COLORS.blue} />
      </View>

      <View style={styles.sectionHeading}>
        <View>
          <Text style={styles.sectionTitle}>{t('Recent activity')}</Text>
          <Text style={styles.sectionSubtitle}>{t('Your latest farm checks and questions')}</Text>
        </View>
        {counts != null && <Text style={styles.countPill}>{counts.totalActivityCount} total</Text>}
      </View>

      {loading && !dashboard ? (
        <View style={styles.stateCard}><ActivityIndicator color={COLORS.green} /><Text style={styles.stateText}>{t('Loading your farm dashboard…')}</Text></View>
      ) : error ? (
        <View style={styles.stateCard}>
          <Text style={styles.stateTitle}>{t('Dashboard unavailable')}</Text>
          <Text style={styles.stateText}>{t(error)}</Text>
          <TouchableOpacity style={styles.retryButton} onPress={() => loadDashboard(true)} accessibilityRole="button">
            <Text style={styles.retryText}>{t('Try again')}</Text>
          </TouchableOpacity>
        </View>
      ) : dashboard?.recentActivities?.length ? (
        <View style={styles.activityList}>
          {dashboard.recentActivities.map((activity, index) => (
            <ActivityRow key={activity.activityId} activity={activity} last={index === dashboard.recentActivities.length - 1} />
          ))}
        </View>
      ) : (
        <View style={styles.emptyCard}>
          <View style={styles.emptyMark}><Text style={styles.emptyGlyph}>✦</Text></View>
          <Text style={styles.emptyTitle}>{t('Your farm story starts here')}</Text>
          <Text style={styles.emptyText}>{t('Your completed advisory questions, weather checks, and leaf scans will appear in this list.')}</Text>
        </View>
      )}
      <Text style={styles.privacyNote}>{t('Only your account’s activity is shown here.')}</Text>
    </ScrollView>
  );
}

function StatCard({ label, value, icon, tint }) {
  return (
    <View style={styles.statCard}>
      <View style={[styles.statIcon, { backgroundColor: tint }]}><Text style={styles.statGlyph}>{icon}</Text></View>
      <Text style={styles.statValue}>{value ?? '—'}</Text>
      <Text style={styles.statLabel}>{label}</Text>
    </View>
  );
}

function ActivityRow({ activity, last }) {
  const { language, t } = useLanguage();
  const typeLabel = activity.type === 'diseaseDetection' ? t('Leaf scan') : activity.type === 'weather' ? t('Weather') : t('Advisory');
  let summary = activity.summary;
  if (language !== 'en' && summary) {
    if (activity.type === 'advisory') {
      summary = t(summary).replace(/^Farming question about /, t('Farming question about') + ' · ');
    } else if (activity.type === 'weather') {
      summary = summary.replace(/^Forecast for /, t('Forecast for') + ' · ');
    } else if (activity.type === 'diseaseDetection') {
      summary = summary.replace(/^[^·]+(?= · )/, crop => t(crop));
    }
  }
  const icon = activity.type === 'diseaseDetection' ? '⌕' : activity.type === 'weather' ? '☼' : '✦';
  const dateLabel = new Date(activity.createdAt).toLocaleString(language + '-IN', { month: 'short', day: 'numeric', hour: 'numeric', minute: '2-digit' });

  return (
    <View style={[styles.activityRow, !last && styles.activityDivider]}>
      <View style={styles.activityIcon}><Text style={styles.activityGlyph}>{icon}</Text></View>
      <View style={styles.activityCopy}>
        <View style={styles.activityTitleRow}>
          <Text style={styles.activityTitle} numberOfLines={1}>{t(activity.title)}</Text>
          <Text style={styles.activityTime}>{dateLabel}</Text>
        </View>
        <Text style={styles.activitySummary} numberOfLines={2}>{summary}</Text>
        <Text style={styles.activityType}>{typeLabel}</Text>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { paddingHorizontal: 20, paddingTop: 18, paddingBottom: 28 },
  header: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginBottom: 22 },
  farmerDetails: { flex: 1, marginRight: 12 },
  eyebrow: { color: COLORS.green, fontSize: 10, fontWeight: '800', letterSpacing: 1.1, marginBottom: 7 },
  greeting: { color: COLORS.ink, fontSize: 25, fontWeight: '800', letterSpacing: -0.5 },
  location: { color: COLORS.muted, fontSize: 13, marginTop: 4 },
  avatar: { height: 46, width: 46, borderRadius: 16, backgroundColor: COLORS.paleGreen, borderWidth: 1, borderColor: '#D4E5D1', alignItems: 'center', justifyContent: 'center' },
  avatarText: { color: COLORS.green, fontSize: 18, fontWeight: '800' },
  welcomeCard: { minHeight: 177, borderRadius: 23, backgroundColor: COLORS.ink, padding: 20, overflow: 'hidden', flexDirection: 'row', justifyContent: 'space-between', marginBottom: 27 },
  welcomeCopy: { flex: 1, paddingRight: 8 },
  cardOverline: { color: '#BED9BC', fontSize: 10, fontWeight: '800', letterSpacing: 1.1, marginBottom: 11 },
  welcomeTitle: { color: COLORS.white, fontSize: 21, lineHeight: 27, fontWeight: '800', maxWidth: 255 },
  welcomeText: { color: '#D5E4D8', fontSize: 12, lineHeight: 18, marginTop: 8, maxWidth: 260 },
  sunBadge: { position: 'absolute', right: -15, top: 15, width: 80, height: 80, borderRadius: 40, backgroundColor: '#2C6042', alignItems: 'center', justifyContent: 'center' },
  sunGlyph: { color: '#D0E8B1', fontSize: 39, fontWeight: '700' },
  sectionHeading: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', marginBottom: 13 },
  sectionTitle: { color: COLORS.ink, fontSize: 18, fontWeight: '800', letterSpacing: -0.2 },
  sectionSubtitle: { color: COLORS.muted, fontSize: 12, marginTop: 4 },
  statsRow: { flexDirection: 'row', gap: 10, marginBottom: 28 },
  statCard: { flex: 1, minHeight: 121, padding: 12, backgroundColor: COLORS.white, borderWidth: 1, borderColor: COLORS.line, borderRadius: 17 },
  statIcon: { width: 30, height: 30, borderRadius: 10, alignItems: 'center', justifyContent: 'center', marginBottom: 9 },
  statGlyph: { fontSize: 17, color: COLORS.ink, fontWeight: '700' },
  statValue: { color: COLORS.ink, fontSize: 23, fontWeight: '800' },
  statLabel: { color: COLORS.muted, fontSize: 11, marginTop: 3 },
  countPill: { color: COLORS.green, fontSize: 11, fontWeight: '700', backgroundColor: COLORS.paleGreen, paddingHorizontal: 10, paddingVertical: 6, borderRadius: 12 },
  activityList: { backgroundColor: COLORS.white, borderWidth: 1, borderColor: COLORS.line, borderRadius: 18, paddingHorizontal: 14 },
  activityRow: { flexDirection: 'row', paddingVertical: 14, gap: 11 },
  activityDivider: { borderBottomWidth: 1, borderBottomColor: '#EDF1EA' },
  activityIcon: { width: 35, height: 35, borderRadius: 12, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center' },
  activityGlyph: { color: COLORS.green, fontSize: 18, fontWeight: '700' },
  activityCopy: { flex: 1 },
  activityTitleRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  activityTitle: { flex: 1, color: COLORS.ink, fontSize: 13, fontWeight: '800' },
  activityTime: { color: COLORS.muted, fontSize: 10 },
  activitySummary: { color: COLORS.muted, fontSize: 12, lineHeight: 17, marginTop: 4 },
  activityType: { color: COLORS.green, fontSize: 10, fontWeight: '800', marginTop: 5 },
  stateCard: { minHeight: 120, borderRadius: 18, backgroundColor: COLORS.white, borderWidth: 1, borderColor: COLORS.line, alignItems: 'center', justifyContent: 'center', padding: 18 },
  stateTitle: { color: COLORS.ink, fontSize: 15, fontWeight: '800', marginBottom: 6 },
  stateText: { color: COLORS.muted, fontSize: 12, lineHeight: 18, textAlign: 'center', marginTop: 8 },
  retryButton: { paddingHorizontal: 16, paddingVertical: 9, backgroundColor: COLORS.paleGreen, borderRadius: 11, marginTop: 12 },
  retryText: { color: COLORS.green, fontWeight: '800', fontSize: 12 },
  emptyCard: { padding: 22, borderRadius: 18, backgroundColor: COLORS.white, borderWidth: 1, borderColor: COLORS.line, alignItems: 'center' },
  emptyMark: { height: 44, width: 44, borderRadius: 15, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center', marginBottom: 12 },
  emptyGlyph: { color: COLORS.green, fontSize: 23 },
  emptyTitle: { color: COLORS.ink, fontSize: 15, fontWeight: '800', textAlign: 'center' },
  emptyText: { color: COLORS.muted, fontSize: 12, lineHeight: 18, textAlign: 'center', marginTop: 7 },
  privacyNote: { color: '#839186', fontSize: 10, textAlign: 'center', marginTop: 17 },
});
