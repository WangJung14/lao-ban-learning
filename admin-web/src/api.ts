import axios from 'axios';
const api = axios.create({ baseURL: '/api/v1', timeout: 8000 });
export async function checkBackend() {
  const { data } = await api.get<{ service: string; status: string }>('/status');
  if (data.service !== 'lao-ban-learning' || data.status !== 'UP') throw new Error('Invalid response');
  return data;
}
