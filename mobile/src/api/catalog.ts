import { api } from './client';
export type Level = {id:string;name:string;description:string;curriculumId:string;wordCount:number;publishedVersion:string};
export type Topic = {id:string;levelId:string;name:string;wordCount:number};
export type Word = {id:string;hanzi:string;pinyin:string;meaningVi:string;levelId:string;levelName:string};
export type WordDetail = {id:string;hanzi:string;pinyin:string;meaningVi:string;meaningEn:string|null;levels:{id:string;name:string}[];topics:{id:string;name:string}[]};
export type WordPage = {items:Word[];page:number;size:number;totalElements:number;totalPages:number};
export type WordFilters = {keyword:string;levelId?:string;topicId?:string;page:number;size:number};
async function read<T>(path:string,signal?:AbortSignal,params?:object):Promise<T>{
  if(!api.defaults.baseURL) throw new Error('Chưa cấu hình API');
  return (await api.get<T>(path,{signal,params})).data;
}
export const catalog = {
  levels:(signal?:AbortSignal)=>read<Level[]>('/api/v1/levels',signal),
  level:(id:string,signal?:AbortSignal)=>read<Level>('/api/v1/levels/'+encodeURIComponent(id),signal),
  topics:(id:string,signal?:AbortSignal)=>read<Topic[]>('/api/v1/topics',signal,{levelId:id}),
  words:(filters:WordFilters,signal?:AbortSignal)=>read<WordPage>('/api/v1/words',signal,filters),
  detail:(id:string,signal?:AbortSignal)=>read<WordDetail>('/api/v1/words/'+encodeURIComponent(id),signal),
};
