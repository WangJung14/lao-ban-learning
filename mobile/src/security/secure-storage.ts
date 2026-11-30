import * as SecureStore from 'expo-secure-store';

// Authentication policy is not approved; do not persist passwords or real tokens in Sprint 0.
export async function checkSecureStorage() {
  const key = 'laoban.foundation.probe';
  try {
    await SecureStore.setItemAsync(key, 'probe');
    if (await SecureStore.getItemAsync(key) !== 'probe') throw new Error('SecureStore smoke test failed');
  } finally {
    await SecureStore.deleteItemAsync(key);
  }
}
