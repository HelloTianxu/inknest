package com.slisea.words;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Versioned complete assistant/tool replay, separate from the visible answer.
 * No provider credentials, system/user input, guessed reasoning or executable text. */
public final class ChatReplay {
    public static final int MAX_BYTES=160*1024;
    private ChatReplay(){}
    public static String encode(String model,String wireArray,String answer)throws IOException {
        String value="{\"version\":1,\"model\":"+JsonCodec.quote(model)+",\"messages\":"+wireArray+"}";
        validate(value,answer);return value;
    }
    public static String wire(String replay,String model,String answer)throws IOException {
        Map<?,?> root=validate(replay,answer);if(!model.equals(root.get("model")))return null;
        return json(root.get("messages"));
    }
    public static String reasoning(String replay,String answer)throws IOException {
        List<?> messages=(List<?>)validate(replay,answer).get("messages");StringBuilder all=new StringBuilder();
        for(Object raw:messages){Map<?,?> m=(Map<?,?>)raw;Object r=m.get("reasoning_content");if(r instanceof String&&!((String)r).isEmpty()){if(all.length()>0)all.append("\n\n");all.append((String)r);}}
        return all.toString();
    }
    public static Map<?,?> validate(String value,String answer)throws IOException {
        if(value==null||value.getBytes(StandardCharsets.UTF_8).length>MAX_BYTES)throw bad();
        Object parsed=JsonCodec.parse(value);if(!(parsed instanceof Map))throw bad();Map<?,?> root=(Map<?,?>)parsed;
        if(root.size()!=3||!"1".equals(String.valueOf(root.get("version")))||!(root.get("model") instanceof String)||((String)root.get("model")).isEmpty()||!(root.get("messages") instanceof List))throw bad();
        List<?> messages=(List<?>)root.get("messages");if(messages.isEmpty()||messages.size()>16)throw bad();
        Set<String> pending=new LinkedHashSet<String>(),seen=new HashSet<String>();boolean finalSeen=false;
        for(int index=0;index<messages.size();index++){
            if(!(messages.get(index) instanceof Map)||finalSeen)throw bad();Map<?,?> m=(Map<?,?>)messages.get(index);
            for(Object key:m.keySet())if(!Arrays.asList("role","content","reasoning_content","tool_calls","tool_call_id").contains(key))throw bad();
            if("assistant".equals(m.get("role"))){
                if(!pending.isEmpty()||m.containsKey("tool_call_id"))throw bad();Object content=m.get("content");if(content!=null&&!(content instanceof String))throw bad();
                if(m.containsKey("reasoning_content")&&!(m.get("reasoning_content") instanceof String))throw bad();
                Object calls=m.get("tool_calls");
                if(calls==null){if(index!=messages.size()-1||!(content instanceof String)||!answer.equals(((String)content).trim()))throw bad();finalSeen=true;}
                else {if(!(calls instanceof List)||((List<?>)calls).isEmpty()||((List<?>)calls).size()>6)throw bad();for(Object raw:(List<?>)calls){
                    if(!(raw instanceof Map))throw bad();Map<?,?> c=(Map<?,?>)raw;
                    if(c.size()!=3||!"function".equals(c.get("type"))||!(c.get("id") instanceof String)||!((String)c.get("id")).matches("[A-Za-z0-9_-]{1,128}")||!seen.add((String)c.get("id"))||!(c.get("function") instanceof Map))throw bad();
                    Map<?,?> f=(Map<?,?>)c.get("function");if(f.size()!=2||!Arrays.asList("browser_search","browser_read").contains(f.get("name"))||!(f.get("arguments") instanceof String)||!(JsonCodec.parse((String)f.get("arguments")) instanceof Map))throw bad();pending.add((String)c.get("id"));
                }}
            }else if("tool".equals(m.get("role"))){if(m.size()!=3||!(m.get("content") instanceof String)||!pending.remove(m.get("tool_call_id")))throw bad();}
            else throw bad();
        }
        if(!finalSeen||!pending.isEmpty())throw bad();return root;
    }
    private static IOException bad(){return new IOException("Invalid assistant replay; original history preserved");}
    private static String json(Object o)throws IOException {
        if(o==null)return "null";if(o instanceof String)return JsonCodec.quote((String)o);if(o instanceof Number||o instanceof Boolean)return o.toString();
        StringBuilder b=new StringBuilder();if(o instanceof List){b.append('[');for(Object v:(List<?>)o){if(b.length()>1)b.append(',');b.append(json(v));}return b.append(']').toString();}
        if(o instanceof Map){b.append('{');for(Map.Entry<?,?> e:((Map<?,?>)o).entrySet()){if(!(e.getKey() instanceof String))throw bad();if(b.length()>1)b.append(',');b.append(JsonCodec.quote((String)e.getKey())).append(':').append(json(e.getValue()));}return b.append('}').toString();}throw bad();
    }
}
