package com.storyweaver.app
fun <T> branchPath(nodes:List<T>, head:String?, id:(T)->String, parent:(T)->String?):List<T>{
 val index=nodes.associateBy(id);val seen=mutableSetOf<String>();val result=mutableListOf<T>();var cursor=head
 while(cursor!=null){val key=cursor;check(seen.add(key)){"分支存在循环"};val node=index[key]?:break;result.add(node);cursor=parent(node)}
 return result.asReversed()
}