import {useRouter} from 'expo-router';
import {useQuery} from '@tanstack/react-query';
import {catalog} from '../../src/api/catalog';
import {Page,Heading,Caption,Card,Button,Loading,ErrorState,Empty} from '../../src/ui/components';
export default function Library(){
  const router=useRouter();
  const q=useQuery({queryKey:['levels'],queryFn:({signal})=>catalog.levels(signal)});
  return <Page nav><Heading>Thư viện HSK</Heading><Caption>Các cấp độ đã phát hành</Caption>
    {q.isPending?<Loading/>:q.isError?<ErrorState retry={()=>void q.refetch()}/>:q.data.length===0?<Empty/>:q.data.map(l=><Card key={l.id}><Heading>{l.name}</Heading><Caption>{l.description}</Caption><Caption>{l.wordCount} từ · {l.publishedVersion}</Caption><Button label="Xem cấp độ" onPress={()=>router.push({pathname:'/levels/[id]',params:{id:l.id}})}/></Card>)}
  </Page>;
}
