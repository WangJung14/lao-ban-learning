import { Text } from 'react-native';
import { useRouter } from 'expo-router';
import { useQuery } from '@tanstack/react-query';
import { catalog } from '../src/api/catalog';
import { Page,Heading,Caption,Card,Button,Loading,ErrorState,Empty,styles } from '../src/ui/components';
export default function Home(){
  const router=useRouter();
  const q=useQuery({queryKey:['levels'],queryFn:({signal})=>catalog.levels(signal)});
  return <Page nav>
    <Text style={styles.hero}>老板</Text><Heading>Lao Ban Learning</Heading><Caption>Mỗi ngày một bước, mỗi chữ một tiến bộ.</Caption>
    <Button label="Tra cứu từ vựng" onPress={()=>router.push('/words')}/>
    <Heading>Thư viện cấp độ</Heading>
    {q.isPending?<Loading/>:q.isError?<ErrorState retry={()=>void q.refetch()}/>:q.data.length===0?<Empty message="Chưa có cấp độ phát hành."/>:q.data.map(l=><Card key={l.id}><Heading>{l.name}</Heading><Caption>{l.wordCount} từ · {l.description}</Caption><Button label="Xem cấp độ" onPress={()=>router.push({pathname:'/levels/[id]',params:{id:l.id}})}/></Card>)}
    <Button label="Tất cả cấp độ" secondary onPress={()=>router.push('/levels')}/>
    <Button label="Kiểm tra kết nối" secondary onPress={()=>router.push('/diagnostics')}/>
    <Caption>Bản thử nghiệm · Chỉ tra cứu online. Học tập cần đăng nhập, chưa khả dụng trong Sprint 1.</Caption>
  </Page>;
}
