import {Text} from 'react-native';
import {useLocalSearchParams,useRouter} from 'expo-router';
import {useQuery} from '@tanstack/react-query';
import {catalog} from '../../src/api/catalog';
import {Page,Heading,Caption,Body,Card,Button,Loading,ErrorState,Empty,styles} from '../../src/ui/components';
export default function WordDetail(){
  const {id}=useLocalSearchParams<{id:string}>();
  const router=useRouter();
  const q=useQuery({queryKey:['word',id],queryFn:({signal})=>catalog.detail(id,signal),enabled:!!id});
  if(!id)return <Page><Empty message="Thiếu ID từ vựng."/></Page>;
  if(q.isPending)return <Page><Loading/></Page>;
  if(q.isError)return <Page><ErrorState retry={()=>void q.refetch()}/></Page>;
  const w=q.data;
  return <Page><Card><Text style={styles.hero}>{w.hanzi}</Text><Caption>{w.pinyin}</Caption><Heading>{w.meaningVi}</Heading>{w.meaningEn&&<Caption>{w.meaningEn}</Caption>}</Card>
    <Heading>Cấp độ</Heading>{w.levels.map(l=><Button secondary key={l.id} label={l.name} onPress={()=>router.push({pathname:'/levels/[id]',params:{id:l.id}})}/>)}
    {w.topics.length>0&&<Card><Heading>Chủ đề</Heading>{w.topics.map(t=><Body key={t.id}>{t.name}</Body>)}</Card>}
    <Caption>Audio và dữ liệu nét chữ chưa có trong bản demo này.</Caption>
    <Button label="Đăng nhập để học" onPress={()=>router.push('/account-required')}/>
  </Page>;
}
