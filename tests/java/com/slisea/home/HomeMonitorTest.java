package com.slisea.home;
import java.util.Arrays;
import javax.swing.*;
import java.awt.*;

public final class HomeMonitorTest {
    private static int count;
    private static void ok(boolean value,String label) { if(!value) throw new AssertionError(label); count++; System.out.println("PASS "+label); }
    private static MemoryStats parse(String s) { return MemoryStats.parse(Arrays.asList(s.split("\n"))); }
    public static void main(String[] args) throws Exception {
        MemoryStats m=parse("MemTotal: 514724 kB\nMemFree: 14636 kB\nBuffers: 123292 kB\nCached: 145820 kB\nSReclaimable: 11396 kB\nShmem: 13288 kB");
        ok(m.estimated&&m.availableKb==281856&&m.usedKb==232868,"old-kernel snapshot deducts reclaimable cache not shared memory");
        ok(m.display().equals("227 / 502 MiB  (约45%)"),"estimated display uses honest units and approximate marker");
        ok(parse("MemTotal: 1000 kB\nMemAvailable: 0 kB\nMemFree: 900 kB").usedKb==1000,"real available zero not replaced with free");
        ok(!parse("MemTotal: 1000 kB\nMemFree: 20 kB\nMemAvailable: 600 kB").estimated,"prefer kernel MemAvailable");
        ok(parse("MemTotal: 1000 kB\nMemFree: 20 kB\nMemAvailable: 600 kB").usedKb==400,"modern kernel formula");
        ok(parse("MemTotal: 1000 kB\nMemFree: 10 kB").usedKb==990,"missing optional cache fields");
        ok(parse("MemTotal: 1000 kB\nMemFree: 10 kB\nCached: 20 kB\nShmem: 99 kB").availableKb==10,"cache cannot go negative");
        ok(parse("MemTotal: 1000 kB\nMemFree: 9999 kB").usedKb==0,"available clamped to total");
        ok(parse("MemTotal: 1000 kB")==null,"missing availability rejected");
        ok(parse("MemTotal: bogus kB\nMemFree: 10 kB")==null,"malformed total rejected");
        ok(parse("MemTotal: -1 kB\nMemFree: 10 kB")==null,"negative total rejected");
        ok(parse("MemTotal: 9223372036854775807 kB\nMemFree: 10 kB")==null,"overflow input rejected");
        ok(parse("MemTotal: 1000 kB\nMemFree: 10 kB\nFree 2000 kB").totalKb==1000,"vendor diagnostic appendix ignored");
        ok(parse("MemTotal: 1000 kB\nMemFree: 20 kB").usedKb!=parse("MemTotal: 1000 kB\nMemFree: 30 kB").usedKb,"new sample changes result no cached value");
        SwingUtilities.invokeAndWait(new Runnable(){ public void run() {
            for(int h:new int[]{70,83,96}) {
                JLabel v=new JLabel("227 / 502 MiB (约45%)"); v.setFont(new Font("SansSerif",Font.BOLD,12));
                MonitorRow row=new MonitorRow("内存占用",v); row.setSize(1040,h); row.doLayout();
                ok(v.getParent()==row,"value fills row directly at height "+h);
                ok(v.getVerticalAlignment()==SwingConstants.CENTER,"value vertical alignment at "+h);
                ok(Math.abs(v.getY()+v.getHeight()/2.0-h/2.0)<=1,"value content centered at "+h);
                ok(v.getY()>=8&&h-v.getY()-v.getHeight()>=8,"balanced vertical insets at "+h);
                JLabel n=(JLabel)row.getComponent(0);
                ok(n.getY()==v.getY()&&n.getHeight()==v.getHeight(),"label and value share vertical box at "+h);
            }
        }});
        System.out.println("HomeMonitorTest: "+count+" assertions passed");
    }
}
