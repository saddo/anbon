package io.github.saddo.anbon;
import java.util.*;
public class CoreTest {
  static List<Core.Row> d=new ArrayList<>(); static int n=0;
  static Core.Row cp(Core.Row a){Core.Row r=new Core.Row();r.id=a.id;r.when=a.when;r.posted=a.posted;r.readAt=a.readAt;r.key=a.key;r.title=a.title;r.text=a.text;r.sub=a.sub;r.msg=a.msg;r.read=a.read;r.active=a.active;r.reason=a.reason;return r;}
  static Core c=new Core(new Core.Store(){
    public Core.Row last(String k){for(int i=d.size()-1;i>=0;i--)if(d.get(i).key.equals(k))return cp(d.get(i));return null;}
    public List<Core.Row> unread(String k){List<Core.Row> o=new ArrayList<>();for(Core.Row r:d)if(r.key.equals(k)&&!r.read)o.add(cp(r));return o;}
    public long insert(Core.Row r){r.id=d.size()+1;d.add(cp(r));return r.id;} public void update(Core.Row r){d.set((int)r.id-1,cp(r));}});
  static long post(String k,String t,long w,boolean m){Core.Row r=new Core.Row();r.key=k;r.text=t;r.when=w;r.msg=m;return c.posted(r);}
  static Core.Row g(long i){return d.get((int)i-1);} static void ok(boolean b,String m){if(!b)throw new AssertionError(m);System.out.println("ok "+(++n)+" "+m);}
  public static void main(String[] a){Core.Rule def=new Core.Rule(),keep=new Core.Rule(),app=new Core.Rule();keep.keep=true;app.appRead=true;
    long[] s=new long[5];for(int i=0;i<5;i++)s[i]=post("shop"+i,"할인"+i,i,false);
    c.removed("shop0","g",1,def,100);for(int i=1;i<5;i++)c.removed("shop"+i,"g",9,def,100);
    ok(g(s[0]).read&&!g(s[1]).read&&!g(s[4]).read&&g(s[4]).reason==9,"5개 중 1개 누름 → 앱이 없앤 4개는 안 읽음");
    long k1=post("kakao","안녕",1,true),k2=post("kakao","ㅋㅋ",2,true),k3=post("kakao","ㅋㅋ",3,true);
    ok(k1!=k2&&k2!=k3&&!g(k1).active&&g(k3).active,"같은 방 메시지마다 한 줄, 같은 말도 따로");
    c.removed("kakao","g",1,def,1);ok(g(k1).read&&g(k2).read&&g(k3).read,"대화방을 열면 그 방 메시지 모두 읽음");
    long e1=post("evt","A",1,false),e2=post("evt","B",2,false);c.removed("evt","g",1,def,1);ok(!g(e1).read&&g(e2).read,"내용이 바뀐 일반 알림은 마지막 것만 읽음");
    long p=post("w","비",1,false);ok(post("w","비",9,false)==p&&g(p).when==9,"같은 내용 반복 갱신은 한 줄");c.removed("w","g",2,def,1);ok(g(p).read,"밀어서 지움 → 읽음");
    ok(post("w","비",20,false)!=p,"지운 뒤 다시 온 같은 알림은 새 줄");
    long q=post("claude","완료",1,false);c.removed("claude","g",2,keep,1);ok(!g(q).read,"Claude: 지워도 안 읽음 유지");
    long q2=post("claude","완료2",2,false);c.removed("claude","g",1,keep,1);ok(g(q2).read,"Claude: 누르면 읽음");
    long r=post("x","1",1,false);c.removed("x","g",8,app,1);ok(g(r).read,"앱별 설정: 앱이 없애면 읽음");
    long m=post("c1","1",1,false);c.summaryRemoved("G",2,1000);c.removed("c1","G",12,def,1500);ok(g(m).read,"묶음째 밀어서 지움 → 안의 알림 읽음");
    long m2=post("c2","1",1,false);c.summaryRemoved("G",8,2000);c.removed("c2","G",12,def,2500);ok(!g(m2).read,"묶음을 앱이 없앰 → 안 읽음");
    long y=post("lc","1",1,false);c.removed("lc","g",10,def,1);ok(!g(y).read&&!g(y).active,"알림창 비우기: 안 읽음으로 남음");
    long z=post("s","1",1,false);c.removed("s","g",18,def,1);ok(!g(z).read&&post("s","1",1,false)==z&&g(z).active,"다시 알림: 안 읽음 유지, 중복 없음");  TimeZone kst=TimeZone.getTimeZone("Asia/Seoul"); long d0=1798383600000L; /* 2026-12-28 00:00 KST */
  ok(Core.nextAt(d0+19*3600000L,1200,kst)==d0+20*3600000L&&Core.nextAt(d0+20*3600000L,1200,kst)==d0+44*3600000L,"다시 알림: 오늘 지났으면 내일");
  Map<String,Integer> cnt=new LinkedHashMap<>(); cnt.put("Claude",3); cnt.put("사람인",2); ok(Core.summary(cnt).equals("Claude 3, 사람인 2"),"다시 알림 문구"); cnt.put("A",1); cnt.put("B",1); ok(Core.summary(cnt).equals("Claude 3, 사람인 2, A 1 외 1개 앱"),"앱이 많을 때");
  }
}
