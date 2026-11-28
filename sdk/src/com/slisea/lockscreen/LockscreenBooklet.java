package com.slisea.lockscreen;

import com.amazon.kindle.booklet.*;
import javax.swing.*;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.io.*;
import java.net.*;
import java.util.List;

/** Lockscreen photo settings, explicit session-scoped phone receiver. */
public class LockscreenBooklet extends AbstractBooklet {
    private PhotoStore store;
    private NativeScreensaver nativeScreen;
    private volatile PhotoReceiver receiver;
    private final Object receiverLock = new Object();
    private volatile boolean receiverAllowed;
    private JLabel status, connection, pairCode, receiverHint;
    private JPanel rows, root;
    private JButton receive;
    private BookletContext context;
    private boolean working;
    @Override public String getName(){return "锁屏配置";}
    @Override public void create(BookletContext ctx){
        super.create(ctx);context=ctx;
        root=new JPanel(new BorderLayout(0,12));root.setBackground(Color.WHITE);
        root.setBorder(BorderFactory.createEmptyBorder(12,20,12,20));
        JPanel head=new JPanel(new BorderLayout());head.setBackground(Color.WHITE);
        JPanel heading=new JPanel(new GridLayout(2,1));heading.setBackground(Color.WHITE);
        heading.add(label("锁屏配置",18));heading.add(label("手机推送照片 · 保留正常休眠",10));
        head.add(heading,BorderLayout.NORTH);
        connection=label("访问地址：接收未开启",11);
        pairCode=label("配对码：—",14);
        receiverHint=label("开启接收后，在同一WiFi的手机浏览器访问。",10);
        JPanel controls=new JPanel(new FlowLayout(FlowLayout.LEFT));controls.setBackground(Color.WHITE);
        receive=button("开启照片接收");receive.addActionListener(e->toggle());controls.add(receive);
        JButton refresh=button("刷新照片");refresh.addActionListener(e->refresh());controls.add(refresh);
        JButton defaults=button("恢复默认图");defaults.addActionListener(e->work(new Job(){public void run()throws Exception{nativeScreen.restore();}}));controls.add(defaults);
        head.add(controls,BorderLayout.SOUTH);root.add(head,BorderLayout.NORTH);
        rows=new JPanel();rows.setBackground(Color.WHITE);rows.setLayout(new BoxLayout(rows,BoxLayout.Y_AXIS));
        JPanel content=new JPanel(new BorderLayout(0,12));content.setBackground(Color.WHITE);
        JPanel pairing=new JPanel(new GridLayout(3,1,0,6));pairing.setBackground(Color.WHITE);
        pairing.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(1,1,1,1,Color.BLACK),BorderFactory.createEmptyBorder(12,14,12,14)));
        pairing.add(connection);pairing.add(pairCode);pairing.add(receiverHint);
        content.add(pairing,BorderLayout.NORTH);
        JScrollPane scroll=new JScrollPane(rows);content.add(scroll,BorderLayout.CENTER);root.add(content,BorderLayout.CENTER);
        JPanel footer=new JPanel(new BorderLayout());footer.setBackground(Color.WHITE);
        status=label("",10);footer.add(status,BorderLayout.NORTH);
        JButton back=button("返回应用");back.addActionListener(e->{stopReceiver();switchToApps();});footer.add(back,BorderLayout.WEST);
        root.add(footer,BorderLayout.SOUTH);
        Container c=ctx.bAq();c.setLayout(new BorderLayout());c.add(root,BorderLayout.CENTER);c.validate();c.repaint();
        try{store=new PhotoStore(new File("/mnt/us/lockscreen/photos"));nativeScreen=new NativeScreensaver(new File("/var/local/custom_screensavers"));refresh();}
        catch(Exception e){status.setText("初始化失败："+e.getMessage());receive.setEnabled(false);}
    }
    @Override public void start(URI uri){super.start(uri);if(store!=null)refresh();}
    @Override public void stop(){stopReceiver();super.stop();}
    @Override public void destroy(){stopReceiver();super.destroy();}
    private JLabel label(String s,int size){JLabel l=new JLabel(s);l.setAlignmentX(Component.LEFT_ALIGNMENT);l.setFont(new Font("SansSerif",Font.BOLD,size));l.setForeground(Color.BLACK);return l;}
    private JButton button(String s){JButton b=new JButton(s);b.setFont(new Font("SansSerif",Font.BOLD,11));b.setBackground(Color.WHITE);b.setForeground(Color.BLACK);b.setFocusPainted(false);b.setBorder(BorderFactory.createCompoundBorder(new MatteBorder(2,2,2,2,Color.BLACK),BorderFactory.createEmptyBorder(8,12,8,12)));return b;}
    private void refresh(){
        if(store==null)return;rows.removeAll();List<String> ids=store.list();
        if(ids.isEmpty())rows.add(label("暂无照片。开启接收后，用手机访问上方地址。",11));
        int index=0;
        for(final String id:ids){
            JPanel row=new JPanel(new BorderLayout());row.setBackground(Color.WHITE);
            row.setMaximumSize(new Dimension(Integer.MAX_VALUE,100));row.setBorder(BorderFactory.createEmptyBorder(12,6,12,6));
            row.add(label("照片 "+(++index)+"  ·  "+id.substring(6,14),12),BorderLayout.WEST);
            JPanel actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.setBackground(Color.WHITE);
            JButton apply=button("设为锁屏");apply.addActionListener(e->work(new Job(){public void run()throws Exception{nativeScreen.apply(store.get(id));}}));actions.add(apply);
            JButton delete=button("删除");delete.addActionListener(e->{try{store.delete(id);refresh();}catch(IOException ex){status.setText(ex.getMessage());}});actions.add(delete);
            row.add(actions,BorderLayout.EAST);rows.add(row);
        }
        if(receiver!=null&&!receiver.running())stopReceiver();
        status.setText("共 "+ids.size()+" / 12 张；"+(nativeScreen.applied()?"已启用自定义图":"使用系统默认图"));
        rows.revalidate();rows.repaint();
    }
    private void toggle(){
        if(receiver!=null){stopReceiver();return;}
        receiverAllowed=true;
        work(new Job(){public void run()throws Exception{
            InputStream in=LockscreenBooklet.class.getResourceAsStream("/lockscreen/index.html");if(in==null)throw new IOException("缺少手机页面");
            ByteArrayOutputStream b=new ByteArrayOutputStream();try{byte[] buf=new byte[4096];int n;while((n=in.read(buf))>=0)b.write(buf,0,n);}finally{in.close();}
            final PhotoReceiver r=new PhotoReceiver(store,b.toByteArray());
            synchronized(receiverLock){if(!receiverAllowed)return;r.start(8081);receiver=r;}
            SwingUtilities.invokeLater(()->{if(receiver==r){receive.setText("关闭照片接收");connection.setText("访问地址：http://"+ip()+":8081");pairCode.setText("配对码："+r.code());receiverHint.setText("15分钟有效；退出应用停止接收。");}});
        }});
    }
    private void stopReceiver(){synchronized(receiverLock){receiverAllowed=false;PhotoReceiver r=receiver;receiver=null;if(r!=null)r.close();}if(receive!=null)receive.setText("开启照片接收");if(connection!=null)connection.setText("访问地址：接收未开启");if(pairCode!=null)pairCode.setText("配对码：—");if(receiverHint!=null)receiverHint.setText("开启接收后，在同一WiFi的手机浏览器访问。");}
    private String ip(){try{java.util.Enumeration<NetworkInterface> ns=NetworkInterface.getNetworkInterfaces();while(ns.hasMoreElements()){NetworkInterface n=ns.nextElement();if(!"wlan0".equals(n.getName()))continue;java.util.Enumeration<InetAddress> as=n.getInetAddresses();while(as.hasMoreElements()){InetAddress a=as.nextElement();if(a instanceof Inet4Address)return a.getHostAddress();}}}catch(Exception ignored){}return "未连接WiFi";}
    private interface Job{void run()throws Exception;}
    private void work(final Job job){
        if(working||store==null)return;working=true;status.setText("处理中…");
        Thread t=new Thread(()->{String error=null;try{job.run();}catch(Exception e){error=e.getMessage();}final String result=error;SwingUtilities.invokeLater(()->{working=false;refresh();status.setText(result==null?"完成。锁屏图在下次原生锁屏时使用。":"失败："+result);});},"lockscreen-action");t.setDaemon(true);t.start();
    }
    private void switchToApps(){try{BookletServices svc=(BookletServices)context.getService(BookletServices.class);svc.a(this,"com.slisea.apps",new BookletServices.SwitchStatus(){public void mv(int s){}});}catch(Exception e){status.setText("返回失败："+e.getMessage());}}
}
