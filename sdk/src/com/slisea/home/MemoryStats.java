package com.slisea.home;

import java.util.List;

/** /proc/meminfo accounting, including old kernels without MemAvailable. */
public final class MemoryStats {
    public final long totalKb, availableKb, usedKb;
    public final boolean estimated;
    private MemoryStats(long total,long available,boolean estimated) {
        totalKb=total; availableKb=Math.max(0,Math.min(total,available));
        usedKb=totalKb-availableKb; this.estimated=estimated;
    }
    public static MemoryStats parse(List<String> lines) {
        long total=-1,free=-1,available=-1,buffers=0,cached=0,reclaim=0,shared=0;
        for(String line:lines) {
            String[] fields=line.trim().split("\\s+");
            if(fields.length<3 || !"kB".equals(fields[2])) continue;
            long n; try { n=Long.parseLong(fields[1]); } catch(NumberFormatException e) { continue; }
            if(n<0 || n>Long.MAX_VALUE/16) continue;
            String key=fields[0];
            if("MemTotal:".equals(key)) total=n;
            else if("MemFree:".equals(key)) free=n;
            else if("MemAvailable:".equals(key)) available=n;
            else if("Buffers:".equals(key)) buffers=n;
            else if("Cached:".equals(key)) cached=n;
            else if("SReclaimable:".equals(key)) reclaim=n;
            else if("Shmem:".equals(key)) shared=n;
        }
        if(total<=0 || (available<0 && free<0)) return null;
        // Approximation only: no kernel zone watermarks; don't count shmem as reclaimable cache.
        return new MemoryStats(total,available>=0?available:free+buffers+Math.max(0,cached+reclaim-shared),available<0);
    }
    public String display() {
        int percent=(int)Math.round(usedKb*100.0/totalKb);
        return usedKb/1024+" / "+totalKb/1024+" MiB  ("+(estimated?"约":"")+percent+"%)";
    }
}
