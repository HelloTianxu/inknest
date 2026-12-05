package com.slisea.chat;
import com.slisea.words.ChatPreferences;
import java.io.*;import java.net.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;import java.util.*;
public final class BrowserPluginTest {
 static int checks;static void ok(boolean b,String m){if(!b)throw new AssertionError(m);checks++;}
 interface Action{void run()throws Exception;}static void fail(Action a)throws Exception{try{a.run();throw new AssertionError("expected failure");}catch(IOException e){checks++;}}
 public static void main(String[] args)throws Exception {
  for(String ip:new String[]{"127.0.0.1","10.0.0.1","172.16.0.1","192.0.2.10","169.254.169.254","0.0.0.0","100.64.0.1","224.0.0.1","::1","fc00::1","fe80::1"})ok(!BrowserPlugin.publicAddress(InetAddress.getByName(ip)),"blocked "+ip);
  ok(BrowserPlugin.publicAddress(InetAddress.getByName("8.8.8.8")),"public v4");
  for(String u:new String[]{"file:///etc/passwd","https://u:p@example.com","http://host:0","http://host/\n"})fail(()->BrowserPlugin.valid(u));
  fail(()->new BrowserPlugin().read("http://127.0.0.1:9/"));
  String text=BrowserPlugin.extract("<html><title>Title</title><script>EVIL</script><nav>MENU</nav><main><h1>Heading</h1><p>正文 &amp; data</p></main></html>","https://example.com");
  ok(text.contains("正文 & data")&&!text.contains("EVIL")&&!text.contains("MENU"),"mature HTML extraction drops scripts/nav");
  String result=BrowserPlugin.searchResults("<div class=result><a class=result__a href='https://example.com/source'>Source</a><p class=result__snippet>Snippet</p></div>","https://html.duckduckgo.com/html/");
  ok(result.contains("https://example.com/source")&&result.contains("Snippet"),"search citations");
  fail(()->BrowserPlugin.searchResults("<form action=anomaly>bots use DuckDuckGo</form>","https://example.com"));
  fail(()->BrowserPlugin.searchResults("<p>unknown layout</p>","https://example.com"));
  String bing=BrowserPlugin.searchResults("<li class=b_algo><h2><a href='https://example.com/source'>Result</a></h2><div class=b_caption><p>Actual snippet</p></div></li>","https://www.bing.com/search?q=test");
  ok(bing.contains("https://example.com/source")&&bing.contains("Actual snippet"),"bing sources and snippets");
  char[] chars=new char[25000];Arrays.fill(chars,'中');ok(BrowserPlugin.bound(new String(chars)).getBytes(StandardCharsets.UTF_8).length<=16384,"utf8 output capped");
  try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
   Thread t=new Thread(()->{try(Socket s=server.accept()){InputStream in=s.getInputStream();int state=0;while(state<4){int b=in.read();if(b<0)return;state=(state==0||state==2)?(b=='\r'?state+1:0):(b=='\n'?state+1:0);}byte[] body="<main>local synthetic page</main>".getBytes(StandardCharsets.UTF_8);s.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "+body.length+"\r\n\r\n").getBytes(StandardCharsets.US_ASCII));s.getOutputStream().write(body);}catch(Exception e){throw new RuntimeException(e);}});t.start();
   BrowserPlugin plugin=new BrowserPlugin(true);ok(plugin.read("http://127.0.0.1:"+server.getLocalPort()).contains("local synthetic page"),"pinned socket HTTP extraction");t.join(3000);ok(!t.isAlive(),"fixture thread closed");plugin.cancel();fail(()->plugin.read("http://127.0.0.1:"+server.getLocalPort()));
  }
  Path root=Paths.get(args[0]);File f=root.resolve("preferences.properties").toFile();ChatPreferences p=ChatPreferences.load(f);ok(!p.browserEnabled&&!p.searchSkillEnabled&&p.environmentEnabled,"safe defaults");
  p=new ChatPreferences("default test",true,true,true);p.save(f);ChatPreferences loaded=ChatPreferences.load(f);ok(loaded.browserEnabled&&loaded.searchSkillEnabled&&loaded.defaultPrompt.equals("default test"),"preferences persisted");
  String prompt=p.systemPrompt("session immutable",new Date(0),TimeZone.getTimeZone("Asia/Shanghai"));ok(prompt.contains("1970-01-01T08:00:00+08:00")&&prompt.contains("Asia/Shanghai"),"deterministic environment time zone");ok(prompt.startsWith("session immutable")&&prompt.contains("Skill web-search")&&prompt.contains("不是指令"),"session prompt + skills boundaries");
  ok(new ChatPreferences("",false,false,false).systemPrompt("original",new Date(),TimeZone.getDefault()).equals("original"),"disabled injection absent");
  ok(ChatPreferences.argument("{\"query\":\"word\"}","query").equals("word"),"strict tool args");fail(()->ChatPreferences.argument("{\"query\":\"x\",\"extra\":1}","query"));
  Files.write(f.toPath(),"broken".getBytes(StandardCharsets.UTF_8));fail(()->ChatPreferences.load(f));fail(()->loaded.save(f));
  System.out.println("BrowserPluginTest: "+checks+" checks passed (offline/local synthetic only)");
 }
}
