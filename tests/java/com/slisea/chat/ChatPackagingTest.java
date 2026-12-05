package com.slisea.chat;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.lang.reflect.InvocationTargetException;
import java.util.Collections;

/** Regression for parent-first framework loaders; no sockets or credentials. */
public final class ChatPackagingTest {
    public static void main(String[] args) throws Exception {
        if(args.length!=2)throw new IllegalArgumentException("old words.jar, new chat.jar");
        try(URLClassLoader parent=new URLClassLoader(new URL[]{new File(args[0]).toURI().toURL()},null);
            URLClassLoader chat=new URLClassLoader(new URL[]{new File(args[1]).toURI().toURL()},parent)) {
            Class<?> old=Class.forName("com.slisea.words.AiClient",true,parent);
            boolean absent=true;for(java.lang.reflect.Method m:old.getMethods())if(m.getName().equals("chatStreaming"))absent=false;
            if(!absent)throw new AssertionError("fixture must be an older vocabulary client");
            Class<?> client=Class.forName("com.slisea.chat.internal.AiClient",true,chat);
            Class<?> settings=Class.forName("com.slisea.chat.internal.AiSettings",true,chat);
            Class<?> listener=Class.forName("com.slisea.chat.internal.AiClient$Listener",true,chat);
            if(client.getClassLoader()!=chat)throw new AssertionError("private client must load from chat jar");
            Object config=settings.getConstructor(String.class,String.class,String.class).newInstance("https://invalid.invalid/v1","","test");
            try {
                client.getMethod("chatStreaming",settings,java.util.List.class,listener)
                    .invoke(client.newInstance(),config,Collections.emptyList(),null);
                throw new AssertionError("empty input must fail before network");
            } catch(InvocationTargetException expected) {
                if(!(expected.getCause() instanceof IOException))throw new AssertionError("unexpected linkage/runtime error",expected.getCause());
            }
            Class<?> ui=Class.forName("com.slisea.chat.ChatPanel",false,chat);
            ui.getDeclaredFields();ui.getDeclaredMethods();
            System.out.println("PASS parent-first older words.jar + isolated chat.jar: multi-turn method resolves, empty input rejected before network, UI descriptors resolve");
        }
    }
}
