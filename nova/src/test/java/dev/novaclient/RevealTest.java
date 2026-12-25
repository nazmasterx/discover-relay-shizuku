package dev.novaclient;

/** Deterministic release regression checks, including skipped and duplicate frames. */
public final class RevealTest {
    private static void check(boolean result,String message) {
        if (!result) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        check(Reveal.choose(-1,true)==Reveal.STANDARD,"unknown option");
        check(Reveal.choose(1,true)==Reveal.STANDARD,"default");
        check(Reveal.choose(0,true)==Reveal.QUICK,"quick");
        check(Reveal.choose(2,true)==Reveal.LONGER,"long");
        int samples=0;
        for (int speed=0;speed<3;speed++) {
            check(Reveal.choose(speed,false)==Reveal.STILL,"respect disabled animations");
        }
        for (Reveal mode:Reveal.values()) {
            check(mode.opacity(-99L)==1f,"early frame");
            check(mode.opacity((mode.holdMs-1)*1000000L)==1f,"opaque hold");
            check(mode.opacity((mode.holdMs+mode.fadeMs)*1000000L)==0f,"fully released");
            check(mode.opacity(Long.MAX_VALUE)==0f,"missing frames");
            check(mode.deadlineMs<=295,"bounded cleanup");
            if (mode.fadeMs!=0) {
                check(mode.opacity((mode.holdMs+mode.fadeMs/2)*1000000L)==.5f,"half fade");
            }
            for(int hz:new int[]{24,30,48,60,90,96,120,144}) {
                long step=1000000000L/hz;
                for(int seed=0;seed<120;seed++) {
                    long elapsed=seed*step/120;
                    float last=1f;
                    for(int frame=0;frame<60;frame++) {
                        float alpha=mode.opacity(elapsed);
                        check(alpha<=last && alpha>=0f,"must never flash back");
                        check(alpha==mode.opacity(elapsed),"two callbacks on one frame");
                        if(mode==Reveal.STILL) check(alpha==0f || alpha==1f,"no animation");
                        last=alpha;
                        samples++;
                        elapsed+=step*((frame+seed)%11==1?3:1);
                    }
                    check(last==0f,"cleanup");
                }
            }
        }
        System.out.println("Reveal tests passed across "+samples+" opacity samples");
    }
}
