package com.quantstrato.linkdirect;
import org.json.*;import java.util.*;
public class ExactChunks {
 public static void main(String[]args)throws Exception{
  String body="甲".repeat(3247)+"😀é"+"a".repeat(193)+"#' ;$-&";
  if(body.length()!=3450||ReaderTransfer.bytes(body)!=9947||ReaderTransfer.hash(body)!=143832721L)throw new AssertionError();
  List<String> pieces=ReaderTransfer.split(body,100001,256);
  System.out.println(new JSONObject().put("t","r_start").put("id",100001).put("batch",644162235).put("book","Book1234").put("title","Book").put("ch",3).put("ct","Chapter").put("parts",pieces.size()).put("chars",body.length()).put("bytes",ReaderTransfer.bytes(body)).put("h",ReaderTransfer.hash(body)).put("count",body.codePointCount(0,body.length())));
  for(int i=0;i<pieces.size();i++){String s=pieces.get(i);System.out.println(new JSONObject().put("t","r_data").put("id",100001).put("i",i).put("s",s).put("h",ReaderTransfer.hash(s)));}
  System.out.println(new JSONObject().put("t","r_end").put("id",100001));
 }
}
