import axios from 'axios';

export const api = axios.create({
  baseURL: process.env.EXPO_PUBLIC_API_BASE_URL,
  timeout: 8000,
});

export async function checkBackend() {
  if (!api.defaults.baseURL) throw new Error('Chưa cấu hình EXPO_PUBLIC_API_BASE_URL');
  const { data } = await api.get<{ service: string; status: string }>('/api/v1/status');
  if (data.service !== 'lao-ban-learning' || data.status !== 'UP') {
    throw new Error('Backend response không hợp lệ');
  }
  return data;
}
