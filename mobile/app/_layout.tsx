import { Stack } from 'expo-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { colors } from '../src/theme/tokens';
const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 30000, gcTime: 0 } } });
export default function RootLayout() {
  return <QueryClientProvider client={queryClient}><Stack screenOptions={{headerStyle:{backgroundColor:colors.background},headerTintColor:colors.ink,contentStyle:{backgroundColor:colors.background}}}>
    <Stack.Screen name="index" options={{ title: '老板' }} />
    <Stack.Screen name="levels/index" options={{ title: 'Thư viện' }} />
    <Stack.Screen name="levels/[id]" options={{ title: 'Cấp độ' }} />
    <Stack.Screen name="words/index" options={{ title: 'Từ vựng' }} />
    <Stack.Screen name="words/[id]" options={{ title: 'Chi tiết từ' }} />
    <Stack.Screen name="account-required" options={{ title: 'Tài khoản' }} />
    <Stack.Screen name="diagnostics" options={{ title: 'Kiểm tra nền tảng' }} />
  </Stack></QueryClientProvider>;
}
