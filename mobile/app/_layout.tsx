import { Stack } from 'expo-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { colors } from '../src/theme/tokens';
const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });

export default function RootLayout() {
  return <QueryClientProvider client={queryClient}>
    <Stack screenOptions={{ headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.ink }}>
      <Stack.Screen name="index" options={{ title: '老板' }} />
    </Stack>
  </QueryClientProvider>;
}
