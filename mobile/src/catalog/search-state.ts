export function searchParams(keyword:string,page:number,levelId?:string,topicId?:string){
  return {keyword:keyword.trim(),page,size:20,levelId,topicId};
}
export function nextPage(current:number,total:number){return current+1<total?current+1:current;}
