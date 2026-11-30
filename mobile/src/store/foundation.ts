import { create } from 'zustand';
type State = { result: string; setResult: (result: string) => void };
export const useFoundationStore = create<State>(set => ({result: 'Chưa kiểm tra', setResult: result => set({result})}));
