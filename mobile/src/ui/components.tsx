import type { ReactNode } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { colors, radius, spacing } from '../theme/tokens';
import type { Word } from '../api/catalog';

export function Button({label,onPress,secondary=false,disabled=false}:{label:string;onPress:()=>void;secondary?:boolean;disabled?:boolean}){
  return <Pressable accessibilityRole="button" accessibilityState={{disabled}} disabled={disabled} onPress={onPress} style={[styles.button,secondary&&styles.secondary,disabled&&styles.disabled]}><Text style={[styles.buttonText,secondary&&styles.secondaryText]}>{label}</Text></Pressable>;
}
export function Card({children}:{children:ReactNode}){return <View style={styles.card}>{children}</View>;}
export function Heading({children}:{children:ReactNode}){return <Text accessibilityRole="header" style={styles.heading}>{children}</Text>;}
export function Caption({children}:{children:ReactNode}){return <Text style={styles.caption}>{children}</Text>;}
export function Body({children}:{children:ReactNode}){return <Text style={styles.body}>{children}</Text>;}
export function Page({children,nav=false}:{children:ReactNode;nav?:boolean}){
  return <View style={styles.screen}><ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={styles.page}>{children}</ScrollView>{nav&&<Navigation/>}</View>;
}
function Navigation(){
  const router=useRouter();
  const tabs=[['Trang chủ','/'],['Tra cứu','/words'],['Học tập','/account-required'],['Ôn tập','/account-required'],['Cá nhân','/account-required']] as const;
  return <View style={styles.nav}>{tabs.map(([label,path])=><Pressable key={label} accessibilityRole="button" onPress={()=>router.push(path)} style={styles.navItem}><Text style={styles.navText}>{label}</Text></Pressable>)}</View>;
}
export function Loading(){return <View accessibilityLabel="Đang tải" style={styles.card}><ActivityIndicator color={colors.action}/><Caption>Đang tải...</Caption></View>;}
export function ErrorState({retry}:{retry:()=>void}){return <Card><Heading>Không tải được dữ liệu</Heading><Caption>Kiểm tra kết nối mạng hoặc backend. Chưa hỗ trợ bộ từ offline trong bản này.</Caption><Button label="Thử lại" onPress={retry}/></Card>;}
export function Empty({message='Chưa có dữ liệu'}:{message?:string}){return <Card><Body>{message}</Body></Card>;}
export function WordRow({word,onPress}:{word:Word;onPress:()=>void}){
  return <Pressable accessibilityRole="button" accessibilityLabel={word.hanzi+' '+word.meaningVi} onPress={onPress} style={styles.card}><Text style={styles.hanzi}>{word.hanzi}</Text><Caption>{word.pinyin}</Caption><Body>{word.meaningVi}</Body><Caption>{word.levelName}</Caption></Pressable>;
}
export const styles=StyleSheet.create({
  screen:{flex:1,backgroundColor:colors.background},
  page:{padding:spacing.md,gap:spacing.md,flexGrow:1},
  heading:{fontSize:24,fontWeight:'700',color:colors.ink},
  body:{fontSize:18,color:colors.ink},
  caption:{fontSize:15,color:colors.muted,lineHeight:22},
  card:{backgroundColor:colors.surface,borderWidth:1,borderColor:colors.border,borderRadius:radius.lg,padding:spacing.md,gap:spacing.sm},
  button:{minHeight:52,alignItems:'center',justifyContent:'center',padding:12,backgroundColor:colors.action,borderRadius:radius.md,borderBottomWidth:4,borderBottomColor:colors.depth},
  buttonText:{color:'#FFFFFF',fontWeight:'700',fontSize:16,textAlign:'center'},
  secondary:{backgroundColor:colors.surface,borderWidth:1,borderColor:colors.border,borderBottomWidth:1},
  secondaryText:{color:colors.action},
  disabled:{opacity:0.5},
  hanzi:{fontSize:36,color:colors.ink,fontWeight:'500'},
  hero:{fontSize:64,color:colors.action,fontWeight:'700',textAlign:'center'},
  nav:{flexDirection:'row',backgroundColor:colors.surface,borderTopWidth:1,borderColor:colors.border,padding:6},
  navItem:{flex:1,minHeight:48,justifyContent:'center',alignItems:'center',paddingHorizontal:2},
  navText:{color:colors.ink,fontSize:12,textAlign:'center'},
  input:{backgroundColor:colors.surface,borderColor:colors.muted,borderWidth:1,borderRadius:radius.md,padding:12,color:colors.ink,fontSize:16,minHeight:48},
  row:{flexDirection:'row',gap:8,alignItems:'center',flexWrap:'wrap'},
});
