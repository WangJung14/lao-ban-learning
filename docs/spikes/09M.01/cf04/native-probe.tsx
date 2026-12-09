import React from 'react';
import {Text,View} from 'react-native';
import {createEmptyCard,fsrs,Rating} from 'ts-fsrs';
export default function CF04Probe(){
 const at=new Date('2026-12-07T23:59:30.000Z');
 const f=fsrs({enable_fuzz:false,enable_short_term:true,learning_steps:['1m','10m'],relearning_steps:['10m'],request_retention:0.9});
 const result=f.next(createEmptyCard(at),at,Rating.Good);
 const passed=+result.card.due-+at===600000&&Number.isFinite(result.card.stability);
 return <View><Text>CF04 FSRS probe: {passed?'PASS':'FAIL'}</Text><Text>{result.card.due.toISOString()}</Text></View>;
}
