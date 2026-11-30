import {useRouter} from 'expo-router';
import {Page,Heading,Caption,Card,Button} from '../src/ui/components';
export default function AccountRequired(){
  const router=useRouter();
  return <Page><Card><Heading>Yêu cầu đăng nhập</Heading><Caption>Học tập, ôn tập và bài tập yêu cầu tài khoản. Chức năng đăng nhập chưa được phát hành trong Sprint 1. Bạn vẫn có thể tra cứu từ vựng miễn phí.</Caption><Button label="Tiếp tục tra cứu" onPress={()=>router.replace('/words')}/></Card></Page>;
}
