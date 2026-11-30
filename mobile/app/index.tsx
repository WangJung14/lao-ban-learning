import { useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useQuery } from '@tanstack/react-query';
import { checkBackend } from '../src/api/client';
import { checkLocalDatabase } from '../src/db/foundation';
import { checkSecureStorage } from '../src/security/secure-storage';
import { useFoundationStore } from '../src/store/foundation';
import { colors, spacing, radius } from '../src/theme/tokens';

export default function Home() {
  const backend = useQuery({ queryKey: ['foundation-status'], queryFn: checkBackend, enabled: false });
  const { result, setResult } = useFoundationStore();
  const [busy, setBusy] = useState(false);
  async function verifyLocal() {
    setBusy(true);
    try { await checkLocalDatabase(); await checkSecureStorage(); setResult('SQLite và SecureStore: OK'); }
    catch { setResult('Kiểm tra local thất bại'); }
    finally { setBusy(false); }
  }
  return <ScrollView contentContainerStyle={styles.page}>
    <Text style={styles.brand}>老板</Text>
    <Text style={styles.title}>Lao Ban Learning</Text>
    <Text style={styles.caption}>Sprint 0 · Kiểm tra nền tảng</Text>
    <View style={styles.card}><Text style={styles.hanzi}>学习</Text><Text style={styles.caption}>xuéxí</Text><Text style={styles.title}>Học tập</Text><Text style={styles.caption}>Dữ liệu minh họa, chưa phải bài học.</Text></View>
    <Pressable accessibilityRole="button" disabled={backend.isFetching} onPress={() => void backend.refetch()} style={styles.button}><Text style={styles.buttonText}>Kiểm tra Backend</Text></Pressable>
    {backend.isFetching ? <ActivityIndicator /> : <Text style={styles.caption}>{backend.isError ? 'Không kết nối được Backend' : backend.data ? 'Backend: UP' : 'Chưa kiểm tra Backend'}</Text>}
    <Pressable accessibilityRole="button" disabled={busy} onPress={() => void verifyLocal()} style={styles.button}><Text style={styles.buttonText}>Kiểm tra dữ liệu local</Text></Pressable>
    <Text style={styles.caption}>{busy ? 'Đang kiểm tra...' : result}</Text>
  </ScrollView>;
}
const styles = StyleSheet.create({
  page: {backgroundColor: colors.background, padding: spacing.lg, gap: spacing.md, flexGrow: 1},
  brand: {fontSize: 56, fontWeight: '700', color: colors.action},
  title: {fontSize: 24, color: colors.ink, fontWeight: '600'},
  caption: {fontSize: 16, color: colors.muted},
  card: {backgroundColor: colors.surface, borderColor: colors.border, borderWidth: 1, borderRadius: radius.lg, padding: spacing.lg, alignItems: 'center', gap: spacing.sm},
  hanzi: {fontSize: 64, color: colors.ink},
  button: {minHeight: 52, justifyContent: 'center', alignItems: 'center', backgroundColor: colors.action, borderRadius: radius.md, borderBottomColor: colors.depth, borderBottomWidth: 4},
  buttonText: {color: '#FFFFFF', fontWeight: '600', fontSize: 16},
});
