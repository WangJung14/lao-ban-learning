import {useLocalSearchParams,useRouter} from 'expo-router';
import {useQuery} from '@tanstack/react-query';
import {catalog} from '../../src/api/catalog';
import {Page,Heading,Caption,Card,Button,Loading,ErrorState,Empty} from '../../src/ui/components';
export default function LevelDetail(){
  const {id}=useLocalSearchParams<{id:string}>();
  const router=useRouter();
  const level=useQuery({queryKey:['level',id],queryFn:({signal})=>catalog.level(id,signal),enabled:!!id});
  const topics=useQuery({queryKey:['topics',id],queryFn:({signal})=>catalog.topics(id,signal),enabled:!!id});
  if(!id)return <Page><Empty message="Thiếu ID cấp độ."/></Page>;
  if(level.isError)return <Page><ErrorState retry={()=>void level.refetch()}/></Page>;
  if(level.isPending)return <Page><Loading/></Page>;
  return <Page><Card><Heading>{level.data.name}</Heading><Caption>{level.data.description}</Caption><Caption>{level.data.wordCount} từ</Caption><Button label="Tất cả từ vựng" onPress={()=>router.push({pathname:'/words',params:{levelId:id}})}/></Card><Heading>Chủ đề</Heading>
  {topics.isPending?<Loading/>:topics.isError?<ErrorState retry={()=>void topics.refetch()}/>:topics.data.length===0?<Empty/>:topics.data.map(t=><Card key={t.id}><Heading>{t.name}</Heading><Caption>{t.wordCount} từ</Caption><Button label="Xem từ theo chủ đề" secondary onPress={()=>router.push({pathname:'/words',params:{levelId:id,topicId:t.id,topicName:t.name}})}/></Card>)}</Page>;
}
