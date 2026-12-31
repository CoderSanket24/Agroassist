import React, { createContext, useContext } from 'react';
import { StyleSheet, Text, TouchableOpacity, View } from 'react-native';
import { languages, translate } from './messages.mjs';

export const LanguageContext = createContext('en');

export function useLanguage() {
  const language = useContext(LanguageContext);
  return { language, t: message => translate(language, message) };
}

export function LanguagePicker({ value, onChange, disabled }) {
  return (
    <View style={styles.row} accessibilityRole="radiogroup">
      {Object.entries(languages).map(([code, label]) => (
        <TouchableOpacity
          key={code}
          accessibilityRole="radio"
          accessibilityState={{ checked: value === code, disabled: !!disabled }}
          disabled={disabled}
          style={[styles.choice, value === code && styles.selected]}
          onPress={() => onChange(code)}
        >
          <Text style={[styles.label, value === code && styles.active]}>{label}</Text>
        </TouchableOpacity>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', padding: 3, borderRadius: 14, backgroundColor: '#EDF3EA', marginVertical: 8 },
  choice: { flex: 1, minHeight: 44, justifyContent: 'center', alignItems: 'center', borderRadius: 11 },
  selected: { backgroundColor: '#28734A' },
  label: { color: '#183D2B', fontWeight: '700', fontSize: 14 },
  active: { color: 'white' },
});
