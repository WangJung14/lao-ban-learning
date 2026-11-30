import {render,fireEvent} from '@testing-library/react-native';
import {WordRow,Empty,ErrorState} from '../src/ui/components';
import {searchParams,nextPage} from '../src/catalog/search-state';
jest.mock('expo-router',()=>({useRouter:()=>({push:jest.fn()})}));
test('shows API vocabulary and opens the selected word',()=>{
  const open=jest.fn();
  const {getByText,getByLabelText}=render(<WordRow word={{id:'1',hanzi:'学习',pinyin:'xuéxí',meaningVi:'Học tập',levelId:'2',levelName:'Demo'}} onPress={open}/>);
  expect(getByText('xuéxí')).toBeTruthy();
  expect(getByText('Học tập')).toBeTruthy();
  fireEvent.press(getByLabelText('学习 Học tập'));
  expect(open).toHaveBeenCalledTimes(1);
});
test('empty and retry states are usable',()=>{
  const retry=jest.fn();
  const {getByText}=render(<><Empty message="Không tìm thấy"/><ErrorState retry={retry}/></>);
  expect(getByText('Không tìm thấy')).toBeTruthy();
  fireEvent.press(getByText('Thử lại'));
  expect(retry).toHaveBeenCalledTimes(1);
});
test('builds bounded pagination and trimmed search params',()=>{
  expect(searchParams(' 学 ',0,'level','topic')).toEqual({keyword:'学',page:0,size:20,levelId:'level',topicId:'topic'});
  expect(nextPage(0,2)).toBe(1);
  expect(nextPage(1,2)).toBe(1);
});
