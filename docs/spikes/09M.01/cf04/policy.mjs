// Pure in-memory review transaction model; trustedTime is injected, not device proof.
import {validateStored,encode,decode} from './state.mjs';
const fail=x=>{throw Error(x)};
const copy=x=>JSON.parse(JSON.stringify(x));
const same=(a,b)=>JSON.stringify(a)===JSON.stringify(b);
const id=x=>typeof x==='string'&&/^[A-Za-z0-9._-]{1,128}$/.test(x);
export function commitReview(state,request,scheduler,trust){
 const {owner,ownerEpoch,cardId,semanticVersion,commandId,opportunityId,expectedVersion,rating,at,source,assistance}=request;
 if(owner!==state.owner||ownerEpoch!==state.ownerEpoch||cardId!==state.stored.cardId||semanticVersion!==state.stored.semanticVersion)fail('OWNER_OR_CARD');
 if(!id(commandId)||!id(opportunityId)||!Number.isSafeInteger(expectedVersion)||!Number.isSafeInteger(at)||at<0)fail('REQUEST');
 const payload={owner,ownerEpoch,cardId,semanticVersion,commandId,opportunityId,expectedVersion,rating,at,source,assistance};
 const receipt=state.receipts.find(x=>x.commandId===commandId);
 if(receipt){if(!same(receipt.payload,payload))fail('REPLAY_CONFLICT');return {state,receipt};}
 if(source!=='REVIEW'||![1,2,3,4].includes(rating))fail('INELIGIBLE');
 if(!['NONE','DECLARED_FAILURE','ASSISTED'].includes(assistance)||assistance==='ASSISTED'||assistance==='DECLARED_FAILURE'&&rating!==1)fail('ASSISTANCE');
 if(trust?.status!=='TRUSTED'||trust.acceptedAt!==at||at<state.lastAcceptedAt)fail('CLOCK');
 if(state.version!==expectedVersion)fail('STALE');
 if(state.opportunity.id!==opportunityId||state.opportunity.consumed||state.opportunity.eligible!==true)fail('OPPORTUNITY');
 validateStored(state.stored);
 if(at<state.stored.card.due)fail('NOT_DUE');
 const before=copy(state.stored),next=scheduler.next(decode(before),new Date(at),rating);
 const after=encode(next.card,cardId,semanticVersion);
 if(after.card.due<=at||after.card.last_review!==at||after.card.reps!==before.card.reps+1)fail('INVALID_RESULT');
 const result=copy(state);
 result.version++;result.lastAcceptedAt=at;result.stored=after;result.opportunity.consumed=true;
 const event={commandId,opportunityId,rating,at,before,after,version:result.version};
 result.events.push(event);
 const committed={commandId,payload,event};result.receipts.push(committed);
 return {state:result,receipt:committed};
}
