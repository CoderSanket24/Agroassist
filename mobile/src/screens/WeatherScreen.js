import { useLanguage } from '../i18n/Language';
import React, { useState } from 'react';
import * as Location from 'expo-location';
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

const COLORS = { ink: '#183D2B', green: '#28734A', muted: '#6C7C70', line: '#E0E8DD', paper: '#F5F7F1', white: '#FFFFFF', paleGreen: '#E7F1E6', amber: '#F5E8C9', error: '#A33A2B' };

export default function WeatherScreen({ token }) {
  const { language, t } = useLanguage();
  const [latitude, setLatitude] = useState('');
  const [longitude, setLongitude] = useState('');
  const [crop, setCrop] = useState('');
  const [growthStage, setGrowthStage] = useState('');
  const [showCoordinates, setShowCoordinates] = useState(false);
  const [weather, setWeather] = useState(null);
  const [busy, setBusy] = useState(false);
  const [locating, setLocating] = useState(false);
  const [error, setError] = useState('');

  async function getLocalWeather() {
    setError('');
    setLocating(true);
    try {
      const permission = await Location.requestForegroundPermissionsAsync();
      if (permission.status !== 'granted') {
        setShowCoordinates(true);
        throw new Error('Location access was not granted. Enter coordinates manually to get a forecast.');
      }

      const position = await Location.getCurrentPositionAsync({ accuracy: Location.Accuracy.Balanced });
      const nextLatitude = position.coords.latitude;
      const nextLongitude = position.coords.longitude;
      setLatitude(nextLatitude.toFixed(5));
      setLongitude(nextLongitude.toFixed(5));
      await loadForecast(nextLatitude, nextLongitude);
    } catch (locationError) {
      setError(locationError.message || 'Could not get your location. You can enter coordinates manually.');
      setShowCoordinates(true);
    } finally {
      setLocating(false);
    }
  }

  async function getCoordinatesWeather() {
    const parsedLatitude = Number(latitude);
    const parsedLongitude = Number(longitude);
    if (!latitude.trim() || !longitude.trim() || !Number.isFinite(parsedLatitude) || !Number.isFinite(parsedLongitude)) {
      setError('Enter valid latitude and longitude values.');
      return;
    }
    if (parsedLatitude < -90 || parsedLatitude > 90 || parsedLongitude < -180 || parsedLongitude > 180) {
      setError('Latitude must be between -90 and 90; longitude must be between -180 and 180.');
      return;
    }
    await loadForecast(parsedLatitude, parsedLongitude);
  }

  async function loadForecast(lat, lon) {
    setBusy(true);
    setError('');
    const params = new URLSearchParams({ latitude: String(lat), longitude: String(lon) });
    if (crop.trim()) params.set('crop', crop.trim());
    if (growthStage.trim()) params.set('growthStage', growthStage.trim());
    try {
      const result = await apiRequest('/api/v1/weather/forecast?' + params.toString(), { token });
      setWeather(result);
    } catch (requestError) {
      setWeather(null);
      setError(requestError.message || 'The forecast could not be loaded. Please try again.');
    } finally {
      setBusy(false);
    }
  }

  const current = weather && weather.current;
  const upcoming = weather && weather.forecast ? weather.forecast.slice(0, 8) : [];

  return (
    <ScrollView style={styles.page} contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
      <Text style={styles.eyebrow}>{t('LOCAL FORECAST & FIELD TIPS')}</Text>
      <Text style={styles.heading}>{t('Farm weather')}</Text>
      <Text style={styles.subtitle}>{t('Check local conditions and get practical tips for the next day.')}</Text>

      <View style={styles.requestCard}>
        <View style={styles.locationIntro}>
          <View style={styles.locationIcon}><Text style={styles.locationGlyph}>⌖</Text></View>
          <View style={styles.locationCopy}>
            <Text style={styles.cardTitle}>{t('Weather for your area')}</Text>
            <Text style={styles.cardHint}>{t('Your coordinates are used to request the forecast and are not included in your activity history.')}</Text>
          </View>
        </View>
        <TouchableOpacity
          accessibilityRole="button"
          style={[styles.primaryButton, (locating || busy) && styles.buttonDisabled]}
          onPress={getLocalWeather}
          disabled={locating || busy}
        >
          {locating ? <ActivityIndicator color={COLORS.white} /> : <Text style={styles.primaryButtonText}>{t('Use my current location')}</Text>}
        </TouchableOpacity>

        <TouchableOpacity
          accessibilityRole="button"
          accessibilityState={{ expanded: showCoordinates }}
          style={styles.coordinateToggle}
          onPress={() => setShowCoordinates((visible) => !visible)}
        >
          <Text style={styles.coordinateToggleText}>{showCoordinates ? t('Hide manual location') : t('Enter coordinates manually')}</Text>
          <Text style={styles.coordinateChevron}>{showCoordinates ? '⌃' : '⌄'}</Text>
        </TouchableOpacity>

        {showCoordinates && (
          <View style={styles.manualFields}>
            <View style={styles.coordinateRow}>
              <View style={styles.coordinateField}>
                <Text style={styles.fieldLabel}>{t('Latitude')}</Text>
                <TextInput
                  accessibilityLabel={t('Latitude')}
                  value={latitude}
                  onChangeText={setLatitude}
                  keyboardType="numbers-and-punctuation"
                  style={styles.input}
                  placeholder="e.g. 19.9975"
                  placeholderTextColor="#93A095"
                />
              </View>
              <View style={styles.coordinateField}>
                <Text style={styles.fieldLabel}>{t('Longitude')}</Text>
                <TextInput
                  accessibilityLabel={t('Longitude')}
                  value={longitude}
                  onChangeText={setLongitude}
                  keyboardType="numbers-and-punctuation"
                  style={styles.input}
                  placeholder="e.g. 73.7898"
                  placeholderTextColor="#93A095"
                />
              </View>
            </View>
            <TouchableOpacity
              accessibilityRole="button"
              style={[styles.secondaryButton, (busy || !latitude.trim() || !longitude.trim()) && styles.buttonDisabled]}
              onPress={getCoordinatesWeather}
              disabled={busy || !latitude.trim() || !longitude.trim()}
            >
              {busy ? <ActivityIndicator color={COLORS.green} /> : <Text style={styles.secondaryButtonText}>{t('Get forecast')}</Text>}
            </TouchableOpacity>
          </View>
        )}

        <View style={styles.contextFields}>
          <Text style={styles.contextTitle}>{t('Personalize your tips')}{' '}<Text style={styles.optional}>{t('(optional)')}</Text></Text>
          <View style={styles.coordinateRow}>
            <View style={styles.coordinateField}>
              <Text style={styles.fieldLabel}>{t('Crop')}</Text>
              <TextInput
                accessibilityLabel={t('Crop')}
                value={crop}
                onChangeText={setCrop}
                style={styles.input}
                placeholder={t('e.g. tomato')}
                placeholderTextColor="#93A095"
                maxLength={80}
                autoCapitalize="words"
              />
            </View>
            <View style={styles.coordinateField}>
              <Text style={styles.fieldLabel}>{t('Growth stage')}</Text>
              <TextInput
                accessibilityLabel={t('Growth stage')}
                value={growthStage}
                onChangeText={setGrowthStage}
                style={styles.input}
                placeholder={t('e.g. flowering')}
                placeholderTextColor="#93A095"
                maxLength={80}
                autoCapitalize="words"
              />
            </View>
          </View>
          <Text style={styles.contextHint}>{t('Tips use these details when provided. Refresh after changing them.')}</Text>
          {!!weather && (
            <TouchableOpacity
              accessibilityRole="button"
              style={[styles.secondaryButton, (busy || !latitude.trim() || !longitude.trim()) && styles.buttonDisabled]}
              onPress={getCoordinatesWeather}
              disabled={busy || !latitude.trim() || !longitude.trim()}
            >
              {busy ? <ActivityIndicator color={COLORS.green} /> : <Text style={styles.secondaryButtonText}>{t('Refresh forecast')}</Text>}
            </TouchableOpacity>
          )}
        </View>
        {!!error && <Text accessibilityRole="alert" style={styles.error}>{t(error)}</Text>}
      </View>

      {busy && (
        <View style={styles.loadingCard}>
          <ActivityIndicator color={COLORS.green} />
          <Text style={styles.loadingText}>{t('Getting your local forecast…')}</Text>
        </View>
      )}

      {!!weather && !busy && (
        <View style={styles.results}>
          <View style={styles.currentCard}>
            <View style={styles.currentTop}>
              <View style={styles.currentLocation}>
                <Text style={styles.currentEyebrow}>{t('CURRENT CONDITIONS')}</Text>
                <Text style={styles.placeName}>{weather.location && weather.location.name ? weather.location.name : t('Your area')}{weather.location && weather.location.country ? ', ' + weather.location.country : ''}</Text>
              </View>
              <Text style={styles.weatherIcon}>{weatherGlyph(current && current.weatherCode)}</Text>
            </View>
            <View style={styles.temperatureRow}>
              <Text style={styles.temperature}>{Math.round(current && current.temperatureC != null ? current.temperatureC : 0)}°</Text>
              <View style={styles.conditionCopy}>
                <Text style={styles.condition}>{t(capitalize(current && (current.description || current.condition) || 'Weather'))}</Text>
                <Text style={styles.feelsLike}>{t('Feels like')} {Math.round(current && current.feelsLikeC != null ? current.feelsLikeC : current && current.temperatureC != null ? current.temperatureC : 0)}°C</Text>
              </View>
            </View>
            <View style={styles.currentMetrics}>
              <Metric label={t('Humidity')} value={(current && current.humidityPercent != null ? current.humidityPercent : '—') + '%'} />
              <Metric label={t('Wind')} value={formatNumber(current && current.windSpeedMetersPerSecond) + ' m/s'} />
              <Metric label={t('Crop')} value={crop.trim() || '—'} />
            </View>
          </View>

          <View style={styles.sectionHeading}>
            <View>
              <Text style={styles.sectionTitle}>{t('Next 24 hours')}</Text>
              <Text style={styles.sectionHint}>{t('Forecast updates in 3-hour intervals')}</Text>
            </View>
            <Text style={styles.periodCount}>{upcoming.length} periods</Text>
          </View>
          <View style={styles.forecastList}>
            {upcoming.map((period, index) => (
              <View key={String(period.timeUtc) + '-' + index} style={styles.forecastRow}>
                <Text style={styles.forecastTime}>{formatTime(period.timeUtc, language)}</Text>
                <Text style={styles.forecastIcon}>{weatherGlyph(period.weatherCode)}</Text>
                <View style={styles.forecastCondition}>
                  <Text style={styles.forecastConditionText}>{t(capitalize(period.description || period.condition || 'Weather'))}</Text>
                  <Text style={styles.forecastHumidity}>{t('Humidity')} {period.humidityPercent}%</Text>
                </View>
                <View style={styles.forecastValues}>
                  <Text style={styles.forecastTemp}>{Math.round(period.temperatureC)}°C</Text>
                  <Text style={styles.rainValue}>{t('Rain')} {formatNumber(period.rainfallMm)} mm</Text>
                </View>
              </View>
            ))}
          </View>

          <View style={styles.tipsCard}>
            <View style={styles.tipsHeader}>
              <View style={styles.tipsIcon}><Text style={styles.tipsGlyph}>✦</Text></View>
              <View>
                <Text style={styles.tipsTitle}>{t('Tips for your farm')}</Text>
                <Text style={styles.tipsSubtitle}>{t('Based on the forecast for the next 24 hours')}</Text>
              </View>
            </View>
            {weather.farmingTips && weather.farmingTips.length ? weather.farmingTips.map((tip, index) => (
              <View key={String(index) + '-' + tip} style={styles.tipRow}>
                <Text style={styles.tipBullet}>•</Text>
                <Text style={styles.tipText}>{t(tip)}</Text>
              </View>
            )) : <Text style={styles.tipText}>{t('No farming tips were returned for this forecast.')}</Text>}
          </View>
          <Text style={styles.sourceNote}>{t('Weather data')} · {weather.source || 'OpenWeatherMap'} · {t('Updated')} {formatUpdatedAt(weather.fetchedAtUtc, language)}</Text>
          <Text style={styles.disclaimer}>{t('Use weather tips alongside local field conditions and agricultural guidance.')}</Text>
        </View>
      )}
    </ScrollView>
  );
}

function Metric({ label, value }) {
  return (
    <View style={styles.metric}>
      <Text style={styles.metricLabel}>{label}</Text>
      <Text style={styles.metricValue} numberOfLines={1}>{value}</Text>
    </View>
  );
}

function weatherGlyph(code) {
  if (code >= 200 && code < 300) return '⛈';
  if (code >= 300 && code < 600) return '🌧';
  if (code >= 600 && code < 700) return '❄';
  if (code >= 700 && code < 800) return '🌫';
  if (code === 800) return '☀';
  if (code > 800) return '☁';
  return '◌';
}

function formatTime(value, language) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return '—';
  return new Intl.DateTimeFormat(language + '-IN', { weekday: 'short', hour: 'numeric' }).format(date);
}

function formatUpdatedAt(value, language) {
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return 'just now';
  return new Intl.DateTimeFormat(language + '-IN', { hour: 'numeric', minute: '2-digit' }).format(date);
}

function formatNumber(value) {
  const number = Number(value);
  return Number.isFinite(number) ? number.toFixed(1) : '0.0';
}

function capitalize(value) {
  return value ? value.charAt(0).toUpperCase() + value.slice(1) : value;
}

const styles = StyleSheet.create({
  page: { flex: 1, backgroundColor: COLORS.paper },
  content: { paddingHorizontal: 18, paddingTop: 23, paddingBottom: 32 },
  eyebrow: { color: COLORS.green, fontSize: 10, fontWeight: '800', letterSpacing: 1.2 },
  heading: { color: COLORS.ink, fontSize: 29, fontWeight: '800', letterSpacing: -0.5, marginTop: 7 },
  subtitle: { color: COLORS.muted, fontSize: 13, lineHeight: 19, marginTop: 5, marginBottom: 17 },
  requestCard: { backgroundColor: COLORS.white, borderRadius: 20, padding: 15, borderWidth: 1, borderColor: COLORS.line },
  locationIntro: { flexDirection: 'row', alignItems: 'center', marginBottom: 14 },
  locationIcon: { width: 39, height: 39, borderRadius: 13, backgroundColor: COLORS.paleGreen, alignItems: 'center', justifyContent: 'center', marginRight: 11 },
  locationGlyph: { color: COLORS.green, fontSize: 24, lineHeight: 28 },
  locationCopy: { flex: 1 },
  cardTitle: { color: COLORS.ink, fontSize: 13, fontWeight: '800' },
  cardHint: { color: COLORS.muted, fontSize: 10, lineHeight: 15, marginTop: 3 },
  primaryButton: { minHeight: 47, borderRadius: 13, backgroundColor: COLORS.green, alignItems: 'center', justifyContent: 'center' },
  primaryButtonText: { color: COLORS.white, fontSize: 13, fontWeight: '800' },
  buttonDisabled: { opacity: 0.68 },
  coordinateToggle: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', paddingVertical: 13, marginTop: 2 },
  coordinateToggleText: { color: COLORS.green, fontSize: 11, fontWeight: '800' },
  coordinateChevron: { color: COLORS.muted, fontSize: 19 },
  manualFields: { borderTopWidth: 1, borderTopColor: '#EDF1EA', paddingTop: 12 },
  coordinateRow: { flexDirection: 'row', gap: 10 },
  coordinateField: { flex: 1 },
  fieldLabel: { color: COLORS.ink, fontSize: 10, fontWeight: '700', marginBottom: 5 },
  input: { minHeight: 42, borderRadius: 11, borderWidth: 1, borderColor: COLORS.line, backgroundColor: '#FBFCF9', paddingHorizontal: 10, color: COLORS.ink, fontSize: 12 },
  secondaryButton: { minHeight: 42, borderRadius: 11, borderWidth: 1, borderColor: '#B8D0B7', alignItems: 'center', justifyContent: 'center', marginTop: 11, backgroundColor: COLORS.paleGreen },
  secondaryButtonText: { color: COLORS.green, fontSize: 12, fontWeight: '800' },
  contextFields: { borderTopWidth: 1, borderTopColor: '#EDF1EA', paddingTop: 12 },
  contextTitle: { color: COLORS.ink, fontSize: 11, fontWeight: '800', marginBottom: 8 },
  optional: { color: COLORS.muted, fontWeight: '500' },
  contextHint: { color: COLORS.muted, fontSize: 9, lineHeight: 13, marginTop: 7 },
  error: { color: COLORS.error, fontSize: 11, lineHeight: 16, marginTop: 11 },
  loadingCard: { alignItems: 'center', backgroundColor: COLORS.white, borderColor: COLORS.line, borderWidth: 1, borderRadius: 17, padding: 20, marginTop: 14 },
  loadingText: { color: COLORS.muted, fontSize: 12, marginTop: 10 },
  results: { marginTop: 16 },
  currentCard: { backgroundColor: COLORS.ink, borderRadius: 21, padding: 17 },
  currentTop: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'flex-start' },
  currentLocation: { flex: 1 },
  currentEyebrow: { color: '#C4D7C6', fontSize: 9, fontWeight: '800', letterSpacing: 0.9 },
  placeName: { color: COLORS.white, fontSize: 16, fontWeight: '800', marginTop: 5 },
  weatherIcon: { color: '#F4D98C', fontSize: 34, marginLeft: 8 },
  temperatureRow: { flexDirection: 'row', alignItems: 'center', marginTop: 4 },
  temperature: { color: COLORS.white, fontSize: 54, fontWeight: '300', letterSpacing: -2 },
  conditionCopy: { marginLeft: 11, paddingTop: 7 },
  condition: { color: COLORS.white, fontSize: 13, fontWeight: '700', textTransform: 'capitalize' },
  feelsLike: { color: '#C4D7C6', fontSize: 10, marginTop: 5 },
  currentMetrics: { flexDirection: 'row', borderTopWidth: 1, borderTopColor: '#45644E', paddingTop: 12, marginTop: 10 },
  metric: { flex: 1, paddingRight: 5 },
  metricLabel: { color: '#C4D7C6', fontSize: 9 },
  metricValue: { color: COLORS.white, fontSize: 12, fontWeight: '800', marginTop: 4 },
  sectionHeading: { flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', marginTop: 22, marginBottom: 10 },
  sectionTitle: { color: COLORS.ink, fontSize: 17, fontWeight: '800' },
  sectionHint: { color: COLORS.muted, fontSize: 9, marginTop: 3 },
  periodCount: { color: COLORS.green, backgroundColor: COLORS.paleGreen, borderRadius: 9, paddingHorizontal: 8, paddingVertical: 5, fontSize: 9, fontWeight: '800' },
  forecastList: { backgroundColor: COLORS.white, borderRadius: 17, borderWidth: 1, borderColor: COLORS.line, overflow: 'hidden' },
  forecastRow: { minHeight: 57, flexDirection: 'row', alignItems: 'center', paddingHorizontal: 10, borderBottomWidth: 1, borderBottomColor: '#EDF1EA' },
  forecastTime: { width: 48, color: COLORS.ink, fontSize: 9, fontWeight: '800' },
  forecastIcon: { width: 27, textAlign: 'center', fontSize: 17 },
  forecastCondition: { flex: 1, paddingHorizontal: 5 },
  forecastConditionText: { color: COLORS.ink, fontSize: 10, fontWeight: '700', textTransform: 'capitalize' },
  forecastHumidity: { color: COLORS.muted, fontSize: 8, marginTop: 3 },
  forecastValues: { alignItems: 'flex-end', minWidth: 58 },
  forecastTemp: { color: COLORS.ink, fontSize: 11, fontWeight: '800' },
  rainValue: { color: COLORS.muted, fontSize: 8, marginTop: 3 },
  tipsCard: { backgroundColor: COLORS.white, borderRadius: 18, borderWidth: 1, borderColor: COLORS.line, padding: 15, marginTop: 13 },
  tipsHeader: { flexDirection: 'row', alignItems: 'center', marginBottom: 12 },
  tipsIcon: { width: 32, height: 32, borderRadius: 11, backgroundColor: COLORS.amber, alignItems: 'center', justifyContent: 'center', marginRight: 9 },
  tipsGlyph: { color: '#947329', fontSize: 15 },
  tipsTitle: { color: COLORS.ink, fontSize: 13, fontWeight: '800' },
  tipsSubtitle: { color: COLORS.muted, fontSize: 9, marginTop: 3 },
  tipRow: { flexDirection: 'row', alignItems: 'flex-start', marginTop: 8 },
  tipBullet: { color: COLORS.green, fontSize: 16, lineHeight: 19, marginRight: 8 },
  tipText: { flex: 1, color: COLORS.ink, fontSize: 11, lineHeight: 17 },
  sourceNote: { color: COLORS.muted, fontSize: 9, textAlign: 'center', marginTop: 13 },
  disclaimer: { color: '#87948A', fontSize: 9, lineHeight: 14, textAlign: 'center', marginTop: 7 },
});
