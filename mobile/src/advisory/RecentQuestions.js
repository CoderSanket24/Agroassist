import { useLanguage } from '../i18n/Language';
import { languages, languageCode } from '../i18n/messages.mjs';
import React, { useState, useSyncExternalStore } from 'react';
import { Alert, StyleSheet, Text, TouchableOpacity, View } from 'react-native';

export function entryDetails({ savedAt, context, response }) {
  const date = new Date(savedAt).toLocaleString(languageCode(response?.language) + '-IN', {
    day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit',
  });
  return [languages[languageCode(response?.language)], date, context.crop, context.growthStage, context.season, context.district].filter(Boolean).join(' · ');
}

export default function RecentQuestions({ history, onOpen, onLayout, disabled }) {
  const { t } = useLanguage();
  const { entries, warning } = useSyncExternalStore(history.subscribe, history.snapshot);
  const [expanded, setExpanded] = useState(false);

  function confirmClear() {
    Alert.alert(t('Clear recent questions?'), t('This removes your saved questions and answers on this phone. Your dashboard counts stay the same.'), [
      { text: t('Cancel'), style: 'cancel' },
      { text: t('Clear history'), style: 'destructive', onPress: () => {
        setExpanded(false);
        history.clear();
      } },
    ]);
  }

  return (
    <View style={styles.section} onLayout={onLayout}>
      <View style={styles.header}>
        <Text accessibilityRole="header" style={styles.heading}>{t('Recent questions')}</Text>
        {entries.length > 0 && (
          <TouchableOpacity accessibilityRole="button" disabled={disabled} onPress={confirmClear}
            style={styles.clear} accessibilityLabel={t('Clear recent questions')}>
            <Text style={styles.clearText}>{t('Clear')}</Text>
          </TouchableOpacity>
        )}
      </View>
      {!!warning && <Text accessibilityRole="alert" style={styles.warning}>{t(warning)}</Text>}
      {!entries.length && !warning && <Text style={styles.hint}>{t('Your last 10 questions and answers will appear here on this phone.')}</Text>}
      {entries.length > 0 && (
        <View style={styles.list}>
          {(expanded ? entries : entries.slice(0, 3)).map((entry, index) => (
            <TouchableOpacity key={entry.response.advisoryId} accessibilityRole="button"
              accessibilityHint={t('Opens the saved answer and sources')} disabled={disabled}
              onPress={() => onOpen(entry)} style={[styles.row, index > 0 && styles.divider]}>
              <View style={styles.copy}>
                <Text style={styles.question} numberOfLines={2}>{entry.question}</Text>
                <Text style={styles.details} numberOfLines={1}>
                  {entry.response.generalAi ? t('GENERAL AI ANSWER') + ' · ' : ''}{entryDetails(entry)}
                </Text>
              </View>
              <Text style={styles.arrow}>›</Text>
            </TouchableOpacity>
          ))}
          {entries.length > 3 && (
            <TouchableOpacity accessibilityRole="button" accessibilityState={{ expanded }}
              onPress={() => setExpanded(!expanded)} style={[styles.more, styles.divider]}>
              <Text style={styles.moreText}>{expanded ? t('Show fewer') : t('Show all') + ' (' + entries.length + ')'}</Text>
            </TouchableOpacity>
          )}
        </View>
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  section: { marginTop: 16 },
  header: { minHeight: 44, flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  heading: { flex: 1, fontSize: 17, fontWeight: '800', color: '#183D2B' },
  hint: { fontSize: 13, lineHeight: 19, color: '#526657' },
  clear: { minHeight: 44, minWidth: 54, alignItems: 'flex-end', justifyContent: 'center' },
  clearText: { color: '#526657', fontSize: 13, fontWeight: '600' },
  list: { backgroundColor: '#FFFFFF', borderRadius: 16, borderColor: '#E0E8DD', borderWidth: 1, paddingHorizontal: 15 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingVertical: 14 },
  divider: { borderTopWidth: 1, borderColor: '#E6ECE4' },
  copy: { flex: 1 },
  question: { color: '#183D2B', fontWeight: '700', lineHeight: 20, fontSize: 14 },
  details: { marginTop: 4, color: '#526657', fontSize: 11, lineHeight: 16 },
  arrow: { color: '#28734A', fontSize: 24 },
  more: { minHeight: 46, justifyContent: 'center', alignItems: 'center' },
  moreText: { color: '#28734A', fontSize: 13, fontWeight: '700' },
  warning: { color: '#A33A2B', fontSize: 12, lineHeight: 17, marginBottom: 8 },
});
