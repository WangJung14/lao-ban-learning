import {useEffect,useState} from 'react';
import {TextInput,View} from 'react-native';
import {useLocalSearchParams,useRouter} from 'expo-router';
import {useQuery} from '@tanstack/react-query';
import {catalog} from '../../src/api/catalog';
import {searchParams,nextPage} from '../../src/catalog/search-state';
import {Page,Heading,Caption,Button,WordRow,Loading,ErrorState,Empty,styles} from '../../src/ui/components';
export default function Words(){
  const {levelId,topicId,topicName}=useLocalSearchParams<{levelId?:string;topicId?:string;topicName?:string}>();
  const router=useRouter();
  const [input,setInput]=useState('');
  const [search,setSearch]=useState({keyword:'',page:0});
  useEffect(()=>{const timer=setTimeout(()=>setSearch({keyword:input,page:0}),300);return ()=>clearTimeout(timer);},[input]);
  useEffect(()=>{setSearch(s=>({...s,page:0}));},[levelId,topicId]);
  const filters=searchParams(search.keyword,search.page,levelId,topicId);
  const q=useQuery({queryKey:['words',filters],queryFn:({signal})=>catalog.words(filters,signal)});
  return <Page nav><Heading>{topicName??(levelId?'Danh sách từ':'Tra cứu')}</Heading>
    <TextInput accessibilityLabel="Tìm từ vựng" placeholder="Chữ Hán, Pinyin, nghĩa tiếng Việt" placeholderTextColor="#5F6E80" style={styles.input} value={input} onChangeText={setInput} maxLength={100} autoCorrect={false}/>
    {input!==''&&<Button secondary label="Xóa tìm kiếm" onPress={()=>{setInput('');setSearch({keyword:'',page:0});}}/>}
    {input!==search.keyword?<Loading/>:q.isPending?<Loading/>:q.isError?<ErrorState retry={()=>void q.refetch()}/>:<>
      <Caption>{q.data.totalElements} kết quả</Caption>
      {q.data.items.length===0?<Empty message="Không tìm thấy từ phù hợp."/>:q.data.items.map(w=><WordRow key={w.id} word={w} onPress={()=>router.push({pathname:'/words/[id]',params:{id:w.id}})}/>)}
      {q.data.totalPages>1&&<View style={styles.row}><Button label="Trang trước" secondary disabled={search.page===0} onPress={()=>setSearch(s=>({...s,page:Math.max(0,s.page-1)}))}/><Caption>{search.page+1}/{q.data.totalPages}</Caption><Button label="Trang sau" secondary disabled={search.page+1>=q.data.totalPages} onPress={()=>setSearch(s=>({...s,page:nextPage(s.page,q.data.totalPages)}))}/></View>}
    </>}
  </Page>;
}
