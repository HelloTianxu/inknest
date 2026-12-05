package com.slisea.chat;
/** Explicit opt-in public network smoke test: no model endpoint or API key. */
public final class BrowserSmoke {
 public static void main(String[] args)throws Exception {
  BrowserPlugin plugin=new BrowserPlugin();
  try{String result="search".equals(args[0])?plugin.search(args.length>1?args[1]:"CommonMark"):plugin.read(args.length>1?args[1]:"https://example.com/");System.out.println(result);}
  finally{plugin.cancel();}
 }
}
