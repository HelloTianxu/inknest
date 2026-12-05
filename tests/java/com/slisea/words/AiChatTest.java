package com.slisea.words;

import com.slisea.chat.ChatStore;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Chat validation plus shared-pipeline integration; loopback only, no real key. */
public final class AiChatTest {
    private static int checks;
    interface Task { void run() throws Exception; }
    static void check(boolean yes,String what) { if(!yes)throw new AssertionError(what); checks++; }
    static void fails(Task task,String what) throws Exception {
        try {task.run();} catch(IOException expected) {
            check(expected.getCause()==null,"error has no provider cause");
            check(!expected.getMessage().contains("private-question")&&!expected.getMessage().contains("dummy-test-key"),"safe error text"); return;
        }
        throw new AssertionError("Accepted "+what);
    }
    static String repeat(String s,int n){StringBuilder b=new StringBuilder(); for(int i=0;i<n;i++)b.append(s); return b.toString();}
    static AiClient.Message m(String role,String text){return new AiClient.Message(role,text);}
    static List<AiClient.Message> user(String text){return Collections.singletonList(m("user",text));}
    static String json(String text,String reason){return "{\"choices\":[{\"message\":{\"content\":"+JsonCodec.quote(text)+"},\"finish_reason\":"+JsonCodec.quote(reason)+"}]}";}
    static String event(String delta,String reason){return "data: {\"choices\":[{\"index\":0,\"delta\":"+delta+",\"finish_reason\":"+(reason==null?"null":JsonCodec.quote(reason))+"}]}\n\n";}
    @SuppressWarnings("unchecked")
    public static void main(String[] args)throws Exception {
        AtomicReference<String> reply=new AtomicReference<String>(json("answer","stop"));
        AtomicReference<String> body=new AtomicReference<String>();
        AtomicReference<String> route=new AtomicReference<String>();
        AtomicReference<String> media=new AtomicReference<String>("application/json");
        AtomicInteger count=new AtomicInteger(), status=new AtomicInteger(200);
        ExecutorService executor=Executors.newCachedThreadPool();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.setExecutor(executor);
        server.createContext("/",exchange->{
            try {
                count.incrementAndGet(); route.set(exchange.getRequestURI().getPath());
                ByteArrayOutputStream bytes=new ByteArrayOutputStream(); byte[] buffer=new byte[4096]; int n;
                while((n=exchange.getRequestBody().read(buffer))!=-1)bytes.write(buffer,0,n);
                body.set(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
                exchange.getResponseHeaders().set("Content-Type",media.get());
                if(status.get()==302) exchange.getResponseHeaders().set("Location","http://127.0.0.1:1/never");
                byte[] output=reply.get().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status.get(),output.length);
                exchange.getResponseBody().write(output);
            } catch(IOException expectedDisconnect) { /* cancellation closes socket */ }
            finally {exchange.close();}
        });
        server.start(); int port=server.getAddress().getPort();
        AiSettings settings=new AiSettings("http://127.0.0.1:"+port+"/custom/v1","dummy-test-key","chat-model");
        Path root=Paths.get(args[0]).toRealPath(); ChatStore store=new ChatStore(root.resolve("integrated").toFile());
        ChatStore.Conversation conversation=store.create("test","");
        try {
            List<AiClient.Message> messages=Arrays.asList(m("system","custom prompt😀"),m("user","first"),m("assistant","earlier"),m("user","private-question\n\"quoted\""));
            check(new AiClient().chatStreaming(settings,messages,null).equals("answer"),"JSON fallback returns final text");
            Map<String,Object> request=(Map<String,Object>)JsonCodec.parse(body.get());
            List<Map<String,Object>> sent=(List<Map<String,Object>>)request.get("messages");
            check(sent.size()==4 && sent.get(0).get("content").equals("custom prompt😀") && sent.get(3).get("content").equals(messages.get(3).content),"exact chat history and escaping");
            check(request.get("stream").equals(Boolean.TRUE)&&request.get("model").equals("chat-model"),"chat stream and chosen model");
            check(!request.containsKey("max_tokens")&&!request.containsKey("temperature"),"no incompatible generation parameters");
            check(!request.containsKey("reasoning_effort"),"legacy three-argument settings omit reasoning effort");
            for (String effort : new String[]{"default", "low", "medium", "high", "xhigh", "max"}) {
                AiSettings chosen=new AiSettings(settings.baseUrl,settings.apiKey,settings.model,effort);
                check(new AiClient().chatStreaming(chosen,messages,null).equals("answer"),"effort chat response");
                Map<String,Object> payload=(Map<String,Object>)JsonCodec.parse(body.get());
                check("default".equals(effort) ? !payload.containsKey("reasoning_effort")
                        : effort.equals(payload.get("reasoning_effort")),"chat effort exact optional payload");
                check(payload.size()==("default".equals(effort)?3:4),"no provider-specific switches");
                check(((List<?>)payload.get("messages")).size()==messages.size(),"effort preserves chat history");
                check(new AiClient().generate(chosen,"test").equals("answer"),"legacy generate still works with effort settings");
                payload=(Map<String,Object>)JsonCodec.parse(body.get());
                check(!payload.containsKey("reasoning_effort")&&Boolean.FALSE.equals(payload.get("stream")),"vocabulary non-stream never sends effort");
                check(new AiClient().generateStreaming(chosen,"test",null).equals("answer"),"legacy stream still works with effort settings");
                payload=(Map<String,Object>)JsonCodec.parse(body.get());
                check(!payload.containsKey("reasoning_effort")&&Boolean.TRUE.equals(payload.get("stream")),"vocabulary stream never sends effort");
            }
            AiSettings deepseek=new AiSettings(settings.baseUrl,settings.apiKey,"DeepSeek-V4-Flash","max");
            new AiClient().chatStreaming(deepseek,messages,null);
            Map<String,Object> ds=(Map<String,Object>)JsonCodec.parse(body.get());
            check("max".equals(ds.get("reasoning_effort"))&&"enabled".equals(((Map<?,?>)ds.get("thinking")).get("type")),"DeepSeek explicit max enables thinking and retains requested effort");
            int effortBefore=count.get();
            for (String effort : new String[]{null,"","auto","none","HIGH"," high","low\n","dummy-test-key"}) {
                try {new AiSettings(settings.baseUrl,settings.apiKey,settings.model,effort);throw new AssertionError("invalid effort accepted");}
                catch(IllegalArgumentException expected){check(!expected.getMessage().contains("dummy-test-key")&&expected.getCause()==null,"invalid effort rejected without echoing secrets");}
            }
            check(effortBefore==count.get(),"invalid effort makes no HTTP request");
            check(route.get().equals("/custom/v1/chat/completions"),"custom route preserved");
            new AiClient().chatStreaming(settings,user("only user"),null); checks++;
            int before=count.get();
            List<List<AiClient.Message>> invalid=new ArrayList<List<AiClient.Message>>();
            invalid.add(null); invalid.add(Collections.<AiClient.Message>emptyList());
            invalid.add(Arrays.asList((AiClient.Message)null));
            invalid.add(Arrays.asList(m("system","only system")));
            invalid.add(Arrays.asList(m("assistant","a")));
            invalid.add(Arrays.asList(m("user","u"),m("user","u")));
            invalid.add(Arrays.asList(m("user","u"),m("assistant","a")));
            invalid.add(Arrays.asList(m("user","u"),m("system","p"),m("user","u")));
            invalid.add(Arrays.asList(m("system","p"),m("system","p"),m("user","u")));
            invalid.add(Arrays.asList(m("developer","p")));
            invalid.add(Arrays.asList(m(null,"u"))); invalid.add(user(null));
            for(String s:new String[]{""," \n\t","\u2003","\u00a0","\uD800","\uDC00","x\uD800y","x\u0000"})invalid.add(user(s));
            for(List<AiClient.Message> bad:invalid)fails(()->new AiClient().chatStreaming(settings,bad,null),"invalid history");
            fails(()->new AiClient().chatStreaming(null,user("u"),null),"null settings");
            fails(()->new AiClient().chatStreaming(new AiSettings(settings.baseUrl,"",""),user("u"),null),"missing model");
            fails(()->new AiClient().chatStreaming(new AiSettings(settings.baseUrl,"","bad model"),user("u"),null),"invalid model");
            fails(()->new AiClient().chatStreaming(settings,user(repeat("a",131073)),null),"input >128KiB");
            fails(()->new AiClient().chatStreaming(settings,user(repeat("中",43691)),null),"UTF8 input >128KiB");
            List<AiClient.Message> eightyOne=new ArrayList<AiClient.Message>();
            for(int i=0;i<81;i++)eightyOne.add(m(i%2==0?"user":"assistant","x"));
            List<AiClient.Message> eightyThree=new ArrayList<AiClient.Message>(eightyOne);
            eightyThree.add(m("assistant","a")); eightyThree.add(m("user","u"));
            fails(()->new AiClient().chatStreaming(settings,eightyThree,null),"83 messages");
            List<AiClient.Message> eightyTwo=new ArrayList<AiClient.Message>();eightyTwo.add(m("system","p"));eightyTwo.addAll(eightyOne);
            fails(()->new AiClient().chatStreaming(settings,eightyTwo,null),"82 messages with system");
            check(before==count.get(),"all validation failures precede network IO");
            new AiClient().chatStreaming(settings,eightyOne,null); checks++;
            new AiClient().chatStreaming(settings,user(repeat("a",131072)),null); checks++;
            new AiClient().chatStreaming(settings,user(repeat("😀",32768)),null); checks++;
            fails(()->new AiClient().chatStreaming(settings,Arrays.asList(m("system","p"),m("user",repeat("a",131072))),null),"system counted in aggregate");
            final StringBuilder reasoning=new StringBuilder(), content=new StringBuilder();
            media.set("text/event-stream");
            reply.set(event("{\"reasoning_content\":\"thought\"}",null)+event("{\"content\":\"你\"}",null)+event("{\"content\":\"好😀\"}","stop")+"data: [DONE]\n\n");
            String answer=new AiClient().chatStreaming(settings,user("u"),(r,c)->{reasoning.append(r);content.append(c);});
            check(answer.equals("你好😀")&&content.toString().equals(answer)&&reasoning.toString().equals("thought"),"SSE separates reasoning and answer");
            conversation=store.save(conversation.withMessages(Arrays.asList(m("user","u"),m("assistant",answer))));
            check(store.load(conversation.id).messages.size()==2,"only final answer committed as pair");
            final ChatStore.Conversation committed=conversation;
            for(String finish:new String[]{"tool_calls","function_call","unknown","length","content_filter"}) {
                reply.set(event("{\"content\":\"partial\"}",finish)+"data: [DONE]\n\n");
                fails(()->new AiClient().chatStreaming(settings,user("u"),null),"non-text or failed completion");
                check(store.load(committed.id).messages.size()==2,"failure preserves prior pairs");
            }
            reply.set(event("{\"content\":\"partial\",\"tool_calls\":[]}",null)+"data: [DONE]\n\n");
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"tool delta without finish");
            reply.set(event("{\"content\":\"answer\"}","stop")+event("{\"tool_calls\":[]}",null)+"data: [DONE]\n\n");
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"tool delta after finish");
            reply.set(event("{\"content\":\"partial\"}",null));
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"incomplete SSE");
            AiClient cancelled=new AiClient();
            reply.set(event("{\"content\":\"partial\"}",null)+event("{\"content\":\"end\"}","stop")+"data: [DONE]\n\n");
            fails(()->cancelled.chatStreaming(settings,user("u"),(r,c)->cancelled.cancel()),"cancel after partial delta");
            check(store.load(committed.id).messages.size()==2,"cancel never commits half turn");
            AiClient preCancelled=new AiClient(); preCancelled.cancel(); before=count.get();
            fails(()->preCancelled.chatStreaming(settings,user("u"),null),"pre-cancel");
            check(before==count.get(),"pre-cancel has no network request");
            reply.set(event("{\"content\":\"compatible\"}",null)+"data: [DONE]\n\n");
            check(new AiClient().chatStreaming(settings,user("u"),null).equals("compatible"),"DONE compatibility without finish reason");
            media.set("application/json");reply.set(json("partial","tool_calls"));
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"JSON tool completion");
            reply.set("{\"choices\":[{\"message\":{\"content\":\"p\",\"function_call\":{}},\"finish_reason\":\"stop\"}]}");
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"JSON function payload");
            reply.set(json(repeat("a",65537),"stop")); fails(()->new AiClient().chatStreaming(settings,user("u"),null),"response 64KiB cap");
            reply.set(json("answer","stop"));status.set(302); before=count.get();
            fails(()->new AiClient().chatStreaming(settings,user("u"),null),"redirect blocked");
            check(count.get()==before+1,"POST not replayed and redirect not followed");status.set(401);
            reply.set("private-question dummy-test-key");fails(()->new AiClient().chatStreaming(settings,user("u"),null),"safe HTTP error");
        } finally {
            server.stop(0);executor.shutdownNow();check(executor.awaitTermination(3,TimeUnit.SECONDS),"server threads stopped");
        }
        try(ServerSocket socket=new ServerSocket()){socket.setReuseAddress(true);socket.bind(new InetSocketAddress("127.0.0.1",port));checks++;}
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(2); boolean active;
        do {active=false;for(Thread thread:Thread.getAllStackTraces().keySet())if(thread.isAlive()&&thread.getName().equals("words-ai-deadline"))active=true;if(active)Thread.yield();}while(active&&System.nanoTime()<deadline);
        check(!active,"no AI watchdogs remain");
        System.out.println("AiChatTest: "+checks+" checks passed (loopback only, dummy key)");
    }
}
