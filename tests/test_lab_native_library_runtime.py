"""Native detail queues keep their identity while only media resolves to local files."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_OBJECT, JSON_ARRAY
from test_lab_export_runtime import method
from tiktokmi.dexpatch import rewrite_anchored

ROOT = pathlib.Path(__file__).resolve().parents[1]


class NativeLibraryPatchTest(unittest.TestCase):
    def test_native_factory_and_media_bridges_are_scoped_and_idempotent(self):
        fixtures = {
            'Factory.smali': '.class public Lcom/ss/android/ugc/aweme/detail/platform/DetailPageComponent;\n.super Ljava/lang/Object;\n.method public onViewCreated(Landroid/view/View;Landroid/os/Bundle;)V\n    .registers 14\n    sget-object v4, LX/0lEv;->LIZ:LX/0sN6;\n    invoke-virtual {p0, v4}, Lcom/ss/android/ugc/aweme/detail/platform/DetailPageComponent;->Tp(LX/0sN6;)LX/1Cow;\n    sget-object v0, LX/0lEv;->LIZ:LX/0sN6;\n    return-void\n.end method\n.method public onDestroyView()V\n    .registers 1\n    return-void\n.end method\n.method public Tp(LX/0sN6;)LX/1Cow;\n    .registers 5\n    const/4 v0, 0x0\n    return-object v0\n.end method\n',
            'Panel.smali': '.class public Lcom/ss/android/ugc/aweme/detail/panel/DetailFragmentPanel;\n.super Ljava/lang/Object;\n.method public initPanel()V\n    .registers 3\n    sget-object v1, LX/0lEv;->LIZ:LX/0sN6;\n    invoke-virtual {p0, v1}, Lcom/ss/android/ugc/aweme/detail/panel/DetailFragmentPanel;->y(LX/0sN6;)Ljava/util/List;\n    move-result-object v0\n    return-void\n.end method\n.method public y(LX/0sN6;)Ljava/util/List;\n    .registers 3\n    if-eqz p1, :empty\n    invoke-virtual {p1}, LX/0sN6;->getItems()Ljava/util/List;\n    move-result-object v0\n    return-object v0\n    :empty\n    const/4 v0, 0x0\n    return-object v0\n.end method\n',
            'Video.smali': '.class public Lcom/ss/android/ugc/aweme/feed/model/Video;\n.super Ljava/lang/Object;\n.method public final getPlayAddr()Lcom/ss/android/ugc/aweme/feed/model/VideoUrlModel;\n    .registers 3\n    const/4 v0, 0x0\n    return-object v0\n.end method\n',
        }
        with tempfile.TemporaryDirectory() as directory:
            for name, source in fixtures.items():
                (pathlib.Path(directory) / name).write_text(source)
            counts = rewrite_anchored(directory)
            self.assertEqual(counts.get('native library feed'), 1)
            self.assertEqual(counts.get('native library model'), 1)
            text = (pathlib.Path(directory) / 'Factory.smali').read_text()
            self.assertIn('move-result-object v4\n    check-cast v4, LX/0sN6;', text)
            self.assertIn('    sget-object v0, LX/0lEv;->LIZ:LX/0sN6;\n    return-void', text)
            self.assertEqual(counts.get('native library local source'), 1)
            for name in ('Factory.smali', 'Video.smali'):
                text = (pathlib.Path(directory) / name).read_text()
                self.assertIn('if-eqz v0, :mi_library_original', text)
                self.assertIn(':mi_library_original\n    const/4 v0, 0x0', text)
            self.assertEqual(counts.get('native library panel model'), 1)
            panel = (pathlib.Path(directory) / 'Panel.smali').read_text()
            self.assertIn('invoke-static/range {p0 .. p1}, Lmi/tiktokmi/LabNativeLibrary;->panelModel', panel)
            self.assertIn('sget-object v1, LX/0lEv;->LIZ:LX/0sN6;', panel)
            self.assertNotIn('sput-object', panel)
            before = panel
            self.assertEqual(rewrite_anchored(directory), {'native library model': 1, 'native library lifecycle': 1, 'native library panel model': 1})
            self.assertEqual((pathlib.Path(directory) / 'Panel.smali').read_text(), before)


@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class NativeLibraryRuntimeTest(unittest.TestCase):
    def test_native_queue_local_media_legacy_data_and_account_lifecycle(self):
        json_object = JSON_OBJECT.replace(' public JSONObject put', ' public JSONObject optJSONObject(String k){Object v=data.get(k);return v instanceof JSONObject?(JSONObject)v:null;}\n public JSONObject put', 1)
        json_array = JSON_ARRAY.replace(' final List<Object> data=', ' public JSONArray(){}public JSONArray(java.util.Collection<?> rows){data.addAll(rows);}public JSONArray(String raw){JSONArray rows=new JSONObject("{\\\"a\\\":"+raw+"}").optJSONArray("a");for(int i=0;i<rows.length();i++)data.add(rows.opt(i));}\n final List<Object> data=', 1)
        sources = {
            'org/json/JSONObject.java': json_object,
            'org/json/JSONArray.java': json_array,
            'android/content/Context.java': '''package android.content;public class Context{public static final String CONNECTIVITY_SERVICE="connectivity";public static java.io.File root;public Context getApplicationContext(){return this;}public java.io.File getFilesDir(){return new java.io.File(root,"files");}public java.io.File getCacheDir(){return new java.io.File(root,"cache");}public Object getSystemService(String key){return new android.net.ConnectivityManager();}}''',
            'android/content/DialogInterface.java': '''package android.content;public interface DialogInterface{interface OnClickListener{void onClick(DialogInterface d,int which);}interface OnCancelListener{void onCancel(DialogInterface d);}}''',
            'android/content/Intent.java': '''package android.content;public class Intent{public static final int FLAG_ACTIVITY_REORDER_TO_FRONT=1;public android.os.Bundle params=new android.os.Bundle();public Intent(){}public Intent(Intent other){params=other.params;}public Intent(Context c,Class<?> type){}public Intent setClass(Context c,Class<?> type){return this;}public Intent putExtra(String key,String value){params.putString(key,value);return this;}public String getStringExtra(String key){return params.getString(key);}public Intent addFlags(int flags){return this;}}''',
            'android/os/Bundle.java': '''package android.os;public class Bundle{final java.util.Map<String,String> values=new java.util.HashMap<>();public void putString(String key,String value){values.put(key,value);}public String getString(String key){return values.get(key);}}''',
            'android/app/Activity.java': '''package android.app;public class Activity extends android.content.Context{public boolean finishing,destroyed,changing;public android.content.Intent intent=new android.content.Intent();public int starts;public android.content.Intent getIntent(){return intent;}public boolean isFinishing(){return finishing;}public boolean isDestroyed(){return destroyed;}public boolean isChangingConfigurations(){return changing;}public void finish(){finishing=true;}public void startActivity(android.content.Intent i){starts++;}}''',
            'android/app/AlertDialog.java': '''package android.app;import android.content.*;public class AlertDialog implements DialogInterface{public static AlertDialog last;public boolean shown;public OnCancelListener cancel;public void setMessage(String s){}public void setOnCancelListener(OnCancelListener l){cancel=l;}public void show(){last=this;shown=true;}public void dismiss(){shown=false;}public static class Builder{public Builder setMessage(String s){return this;}public Builder setNegativeButton(String s,OnClickListener l){return this;}public AlertDialog create(){return new AlertDialog();}}}''',
            'android/net/ConnectivityManager.java': '''package android.net;public class ConnectivityManager{public static boolean connected=true;public NetworkInfo getActiveNetworkInfo(){return new NetworkInfo();}}''',
            'android/net/NetworkInfo.java': '''package android.net;public class NetworkInfo{public boolean isConnected(){return ConnectivityManager.connected;}}''',
            'android/net/Uri.java': '''package android.net;public class Uri{String value;private Uri(String v){value=v;}public static Uri fromFile(java.io.File file){return new Uri(file.toURI().toString().replaceFirst("^file:/+","file:///"));}public String toString(){return value;}}''',
            'mi/tiktokmi/Lab.java': '''package mi.tiktokmi;import java.util.*;class Lab{static boolean accept=true;static Queue<Runnable> io=new ArrayDeque<>();static final Main MAIN=new Main();static boolean enqueue(Runnable r){if(!accept)return false;io.add(r);return true;}static class Main{Queue<Runnable> tasks=new ArrayDeque<>();void post(Runnable r){tasks.add(r);}void drain(){while(!tasks.isEmpty())tasks.remove().run();}}static void drain(){while(!io.isEmpty())io.remove().run();MAIN.drain();}}''',
            'mi/tiktokmi/LabActivity.java': 'package mi.tiktokmi;class LabActivity extends android.app.Activity{}',
            'mi/tiktokmi/LabPlayback.java': '''package mi.tiktokmi;class LabPlayback{static String owner="one",playing="";static long position;static String scope(){return owner;}static boolean visible(android.app.Activity a){return true;}static boolean seek(String id,long value){if(!id.equals(playing))return false;position=value;return true;}}''',
            'mi/tiktokmi/Watch.java': 'package mi.tiktokmi;class Watch{static android.app.Activity current;static android.app.Activity here(){return current;}}',
            'mi/tiktokmi/Version.java': 'package mi.tiktokmi;class Version{static boolean LITE;static String TIKTOK="47.2.41";}',
            'mi/tiktokmi/Diary.java': 'package mi.tiktokmi;class Diary{static void note(String message){System.err.println(message);}}',
            'mi/tiktokmi/LabUi.java': '''package mi.tiktokmi;class LabUi{static String last="";static void notice(android.app.Activity a,String text){last=text;}static android.app.AlertDialog.Builder dialog(android.app.Activity a,String title){return new android.app.AlertDialog.Builder();}}''',
            'mi/tiktokmi/NativeJson.java': '''package mi.tiktokmi;import org.json.*;import com.ss.android.ugc.aweme.feed.model.*;class NativeJson{static boolean fail,failDecode;static String encode(Object post){if(fail)throw new StackOverflowError("recursive model");return ((Aweme)post).json.toString();}static Object decode(String json,Class<?> type){if(failDecode)throw new IllegalArgumentException("invalid snapshot");return new Aweme(new JSONObject(json));}}''',
            'com/ss/android/ugc/aweme/feed/model/Aweme.java': '''package com.ss.android.ugc.aweme.feed.model;import org.json.*;public class Aweme{public JSONObject json;public Video video=new Video();public Aweme(JSONObject j){json=j;}public String getAid(){return json.optString("aweme_id","");}public Video getVideo(){return video;}}''',
            'com/ss/android/ugc/aweme/feed/model/Video.java': '''package com.ss.android.ugc.aweme.feed.model;public class Video{public final VideoUrlModel original=new VideoUrlModel();public int getDuration(){return 10000;}public int getWidth(){return 1080;}public int getHeight(){return 1920;}public VideoUrlModel getPlayAddr(){return original;}}''',
            'com/ss/android/ugc/aweme/feed/model/VideoUrlModel.java': '''package com.ss.android.ugc.aweme.feed.model;import java.util.*;public class VideoUrlModel{public List<String> urls=Collections.singletonList("https://video.test/original");public String uri,id;public void setUrlList(List<String> v){urls=v;}public void setUri(String v){uri=v;}public void setSourceId(String v){id=v;}public void setDuration(double v){}public void setWidth(int v){}public void setHeight(int v){}}''',
            'com/ss/android/ugc/aweme/DetailFeedServiceImpl.java': '''package com.ss.android.ugc.aweme;import java.util.*;import org.json.*;import com.ss.android.ugc.aweme.feed.model.*;public class DetailFeedServiceImpl{public static int calls;public static Runnable during;public static boolean fail;public static List<String> requested;public static int singleCalls;public static boolean empty;public static class Response{public List<Aweme> items=new ArrayList<>();}public Object LIZJ(String ids,String from){calls++;if(during!=null){Runnable r=during;during=null;r.run();}if(fail)throw new RuntimeException("offline");if(ids.contains("\\\""))throw new AssertionError("host batch IDs must be numeric");JSONArray rows=new JSONArray(ids);Response r=new Response();requested=new ArrayList<>();for(int i=rows.length()-1;i>=0;i--){String id=String.valueOf(rows.opt(i));requested.add(id);if(!empty)r.items.add(new Aweme(new JSONObject().put("aweme_id",id).put("desc","fresh").put("digg_count",42)));}return r;}public Object LJIIJJI(String id,String from){singleCalls++;return fail?null:new Aweme(new JSONObject().put("aweme_id",id).put("desc","single").put("digg_count",42));}}''',
            'com/bytedance/router/SmartRouter.java': '''package com.bytedance.router;public class SmartRouter{public static int opens;public static android.app.Activity target;public static Route buildRoute(android.content.Context c,String path){if(!path.equals("//aweme/detail"))throw new AssertionError(path);return new Route();}public static class Route{android.os.Bundle params;public Route withParam(android.os.Bundle p){params=p;return this;}public void open(){opens++;target=new android.app.Activity();target.intent.params=params;if(!params.getString("video_from").equals("from_no_request"))throw new AssertionError();}}}''',
            'X/AsN6.java': 'package X;public class AsN6{}',
            'X/Alk4.java': '''package X;public class Alk4 extends AsN6{public java.util.List<?> posts;public Alk4(java.util.List<?> values){posts=new java.util.ArrayList<>(values);}public java.util.List<?> getItems(){return posts;}public boolean isHasMore(){return false;}public void loadMoreList(Object... args){}}''',
            'X/AQMo.java': '''package X;public class AQMo{public AsN6 model;public AQMo(AsN6 value){model=value;}}''',
            'mi/tiktokmi/Test.java': HARNESS,
        }
        sources['android/os/Bundle.java'] = sources['android/os/Bundle.java'].replace('public String getString', 'public boolean containsKey(String k){return values.containsKey(k);}public String getString')
        sources['android/content/Intent.java'] = sources['android/content/Intent.java'].replace('public Intent putExtra', 'public Intent putExtras(android.os.Bundle p){params=p;return this;}public Intent putExtra')
        sources['mi/tiktokmi/Lab.java'] = r'''package mi.tiktokmi;import java.util.*;class Lab{static int opens;static boolean accept=true;static final Main MAIN=new Main();static boolean enqueue(Runnable r){r.run();return true;}static void open(android.app.Activity a,String p,LabRecord r){opens++;}static class Main{final Queue<Runnable> tasks=new java.util.concurrent.ConcurrentLinkedQueue<>();final List<Runnable> timers=new ArrayList<>();void post(Runnable r){tasks.add(r);}void postDelayed(Runnable r,long ms){timers.add(r);}void removeCallbacks(Runnable r){timers.remove(r);}void drain(){while(!tasks.isEmpty())tasks.remove().run();}void expire(){for(Runnable r:new ArrayList<>(timers)){if(timers.remove(r))r.run();}drain();}}static void drain()throws Exception{java.lang.reflect.Field f=LabNativeLibrary.class.getDeclaredField("WORK");f.setAccessible(true);java.util.concurrent.ThreadPoolExecutor pool=(java.util.concurrent.ThreadPoolExecutor)f.get(null);long end=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(4);java.lang.reflect.Field pf=LabNativeLibrary.class.getDeclaredField("preparation");pf.setAccessible(true);Object pending=pf.get(null);if(pending!=null){java.lang.reflect.Field tf=pending.getClass().getDeclaredField("task");tf.setAccessible(true);java.util.concurrent.Future<?> task=(java.util.concurrent.Future<?>)tf.get(pending);if(task!=null&&!task.isCancelled())task.get(4,java.util.concurrent.TimeUnit.SECONDS);}int idle=0;while(idle<3){if(System.nanoTime()>end)throw new AssertionError("native worker did not finish");idle=pool.getActiveCount()==0&&pool.getQueue().isEmpty()?idle+1:0;Thread.sleep(5);}MAIN.drain();}}'''
        sources['mi/tiktokmi/LabPanels.java']='package mi.tiktokmi;class LabPanels{static boolean visible;static boolean shown(android.app.Activity a){return visible;}static void close(android.app.Activity a){}}'
        sources['androidx/fragment/app/Fragment.java']='package androidx.fragment.app;public class Fragment{public android.content.Intent route;public boolean visible=true;public Fragment(android.content.Intent i){route=i;}public android.os.Bundle getArguments(){return route.params;}public boolean isVisible(){return visible;}}'
        sources['X/AWJt.java']='package X;public class AWJt{public static android.content.Intent LJFF(androidx.fragment.app.Fragment f){return f.route;}}'
        sources['X/AVW4.java']=r'''package X;public interface AVW4{Object execute();void cancel();}'''
        sources['com/ss/android/ugc/aweme/detail/api/DetailApi.java']=r'''package com.ss.android.ugc.aweme.detail.api;
import X.AVW4;import org.json.*;import com.ss.android.ugc.aweme.DetailFeedServiceImpl;import com.ss.android.ugc.aweme.feed.model.Aweme;
public class DetailApi{
 public static final IDetailApi LIZIZ=new Service();public static volatile boolean block,ignoreCancel;public static volatile int cancelled;
 public static volatile java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
 public interface IDetailApi{AVW4 queryAweme(String id,String from,int a,int b,String c,int d,int e,int f,int g);}
 public static class Response{public Object LIZIZ;Response(Object o){LIZIZ=o;}}
 public static class Service implements IDetailApi{public AVW4 queryAweme(String id,String from,int a,int b,String c,int d,int e,int f,int g){return new Call(id);}}
 public static class Call implements AVW4{final String id;Call(String i){id=i;}public Object execute(){if(block){entered.countDown();for(;;)try{release.await();break;}catch(InterruptedException e){if(!ignoreCancel)break;}}Aweme post=(Aweme)new DetailFeedServiceImpl().LJIIJJI(id,"mi_library");return new Response(new JSONObject().put("aweme_detail",post==null?null:post.json).toString());}public void cancel(){cancelled++;if(!ignoreCancel)release.countDown();}}
}'''
        eligibility = method((ROOT / 'inject/java/mi/tiktokmi/OfflineComments.java').read_text(), 'private static boolean hasNativeArchive(')
        sources['mi/tiktokmi/Margy.java'] = 'package mi.tiktokmi;class Margy{static android.content.Context context(){return new android.content.Context();}}'
        sources['mi/tiktokmi/OfflineComments.java'] = 'package mi.tiktokmi;import java.io.*;import java.lang.ref.*;class OfflineComments{static WeakReference<Object> active=new WeakReference<>(null);static String account(){return LabPlayback.scope();}static File archive(String scope,String id){return new File(android.content.Context.root,"comments-"+scope+"-"+id+".zip");}static boolean eligible(String id){return hasNativeArchive(id);}' + eligibility + '}'
        for name in ('LabNativeLibrary', 'LabStore', 'LabRecord', 'LabCue', 'NativeRead'):
            sources[f'mi/tiktokmi/{name}.java'] = (ROOT / f'inject/java/mi/tiktokmi/{name}.java').read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, content in sources.items():
                file = work / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text(content)
            compiled = subprocess.run(['javac', '-encoding', 'UTF-8', '-d', directory] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=40)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            # The host uses legal JVM class names that Java's source syntax cannot spell.
            for file in work.rglob('*.class'):
                data = file.read_bytes()
                for old, new in ((b'X/Alk4', b'X/0lk4'), (b'X/AsN6', b'X/0sN6'), (b'X/AQMo', b'X/0QMo'), (b'X/AVW4', b'X/0VW4'), (b'X/AWJt', b'X/0WJt')):
                    data = data.replace(old, new)
                file.write_bytes(data)
            for old, new in (('Alk4', '0lk4'), ('AsN6', '0sN6'), ('AQMo', '0QMo'), ('AVW4', '0VW4'), ('AWJt', '0WJt')):
                (work / f'X/{old}.class').rename(work / f'X/{new}.class')
            run = subprocess.run(['java', '-cp', directory, 'mi.tiktokmi.Test', str(work / 'app')], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


HARNESS = r'''package mi.tiktokmi;
import java.util.*;import java.io.*;import java.util.concurrent.*;import com.ss.android.ugc.aweme.feed.model.*;import com.ss.android.ugc.aweme.DetailFeedServiceImpl;import com.ss.android.ugc.aweme.detail.api.DetailApi;import com.bytedance.router.SmartRouter;import android.app.*;
public class Test{
 public static class OfflineComponent{final Object post;OfflineComponent(Object p){post=p;}public OfflineComponent Bc(){return this;}public Object LJII(){return post;}}
 public static class Component{public Activity LLJZ;public Object LLLILZ=new Object();public androidx.fragment.app.Fragment page;Component(Activity a){LLJZ=a;}Component(Activity a,android.content.Intent i){LLJZ=a;page=new androidx.fragment.app.Fragment(i);}public androidx.fragment.app.Fragment getFragment(){return page;}}
 static List<?> initialPanel(Object panel,Object global)throws Exception{
  Object model=global;
  try{model=LabNativeLibrary.class.getMethod("panelModel",Object.class,Object.class).invoke(null,panel,global);}catch(NoSuchMethodException missing){}
  return model instanceof X.Alk4?((X.Alk4)model).posts:Collections.emptyList();
 }
 static Component bound;
 static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
 static LabRecord record(String id){LabRecord r=new LabRecord();r.scope=LabPlayback.owner;r.id=id;r.title="saved";return LabStore.remember(new android.content.Context(),r);}
 static void cache(LabRecord r){try{LabStore.saveNativePost(new android.content.Context(),r.scope,r.id,new org.json.JSONObject().put("aweme_id",r.id).toString(),LabStore.coverRevision(),Version.TIKTOK);}catch(Exception e){throw new AssertionError(e);}}
 static void offline(LabRecord r)throws Exception{java.nio.file.Files.write(LabStore.video(new android.content.Context(),r).toPath(),new byte[]{1,2,3});}
 static X.Alk4 bind(){Watch.current=SmartRouter.target;return bind(new Component(Watch.current));}
 static X.Alk4 bind(Component c){bound=c;Object model=LabNativeLibrary.model(c,null);check(model instanceof X.Alk4,"page receives queue");Object op=LabNativeLibrary.operator(c);check(op instanceof X.AQMo&&((X.AQMo)op).model==model,"page and operator share same model");LabNativeLibrary.resumed(Watch.current);return (X.Alk4)model;}
 static List<String> ids(X.Alk4 m){List<String> ids=new ArrayList<>();for(Object p:m.posts)ids.add(((Aweme)p).getAid());return ids;}
 public static void main(String[] args)throws Exception{
  android.content.Context.root=new File(args[0]);android.content.Context c=new android.content.Context();LabActivity library=new LabActivity();Watch.current=library;
  LabRecord a=record("1"),b=record("2");cache(a);offline(b);List<LabRecord> rows=new ArrayList<>(Arrays.asList(a,b));
  LabNativeLibrary.open(library,rows,"2",3500);rows.clear();Lab.drain();check(SmartRouter.opens==1&&DetailFeedServiceImpl.singleCalls==1&&DetailFeedServiceImpl.calls==0,"only missing selected item is fetched");
  X.Alk4 model=bind();check(ids(model).equals(Arrays.asList("1","2")),"cached queue retains source ordering");
  check(initialPanel(bound.LLLILZ,null).size()==2,"native panel's second global-queue read must receive the bound session instead of an empty list");
  X.Alk4 foreign=new X.Alk4(Collections.emptyList());check(initialPanel(new Object(),foreign).isEmpty(),"unrelated panel cannot inherit library queue");
  Aweme local=(Aweme)model.posts.get(1);check(LabNativeLibrary.source(local.getVideo())!=null,"offline model uses local source");check(local.getVideo().getPlayAddr().urls.get(0).startsWith("https://"),"global native metadata untouched");check(LabNativeLibrary.source(new Video())==null,"unrelated model cannot use local media");
  LabPlayback.playing="2";LabNativeLibrary.progress(null,"2");check(LabPlayback.position==3500,"selected timestamp delivered");Lab.MAIN.expire();check(Lab.opens==0,"playing page cancels startup watchdog");
  check(LabNativeLibrary.returnTo(library,"2",4200)&&library.starts==1,"return targets existing native host");
  check(local.json.optLong("digg_count",0)==42,"fresh interaction metadata is retained");new FileOutputStream(OfflineComments.archive("one","2")).close();OfflineComments.active=new java.lang.ref.WeakReference<>(new OfflineComponent(local));check(!OfflineComments.eligible("2"),"library playback does not substitute archived comments");Activity nativePage=Watch.current;Watch.current=new Activity();check(OfflineComments.eligible("2")&&LabNativeLibrary.source(local.getVideo())==null,"ordinary comments policy and other foreground hosts remain isolated");Watch.current=nativePage;
  nativePage.changing=true;LabNativeLibrary.pageDestroyed(bound);LabNativeLibrary.destroyed(nativePage);Activity recreated=new Activity();recreated.intent=nativePage.intent;Watch.current=recreated;bind(new Component(recreated));check(LabNativeLibrary.source(local.getVideo())!=null,"configuration recreation rebinds the same private model");check(LabStore.nativePost(c,"one","2","next-version").isEmpty(),"host version mismatch rejects cached models");
  Activity feedOrigin=new Activity();Watch.current=feedOrigin;LabNativeLibrary.open(feedOrigin,Arrays.asList(a,b),"2",0);Lab.drain();Activity entering=SmartRouter.target;model=bind(new Component(entering));Object enteringVideo=((Aweme)model.posts.get(1)).getVideo();check(LabNativeLibrary.source(enteringVideo)!=null,"embedded library can resolve local media before the target Activity resumes");Watch.current=new Activity();check(LabNativeLibrary.source(enteringVideo)==null,"another foreground Activity cannot borrow an unentered session");Watch.current=entering;LabNativeLibrary.resumed(entering);
  Watch.current=library;int calls=DetailFeedServiceImpl.singleCalls;LabNativeLibrary.open(library,Arrays.asList(a,b),"2",0);Lab.drain();check(DetailFeedServiceImpl.singleCalls==calls,"valid metadata cache avoids online request");model=bind();
  android.content.Intent route=SmartRouter.target.intent;Activity shared=new Activity();Watch.current=shared;Component saf=new Component(shared,route);model=bind(saf);check(ids(model).size()==2,"SAF Fragment token binds with empty Activity intent");check(initialPanel(saf.LLLILZ,null).size()==2,"SAF panel receives same session at its own initialization");
  Component unrelated=new Component(shared,new android.content.Intent().putExtra("id","999"));shared.intent=route;Object original=new Object();check(LabNativeLibrary.model(unrelated,original)==original&&LabNativeLibrary.operator(unrelated)==null,"different Fragment does not inherit stale Activity token");
  LabPlayback.playing="2";LabNativeLibrary.progress(null,"2");saf.page.visible=false;check(LabNativeLibrary.source(((Aweme)model.posts.get(1)).getVideo())==null,"hidden same-Activity page cannot override media");check(initialPanel(saf.LLLILZ,null).isEmpty(),"hidden panel does not inherit a live queue");saf.page.visible=true;
  LabNativeLibrary.pageDestroyed(saf);check(!LabNativeLibrary.owns(shared),"removed Fragment releases playback session");
  android.net.ConnectivityManager.connected=false;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a,b),"2",0);Lab.drain();model=bind();check(ids(model).size()==2&&DetailFeedServiceImpl.singleCalls==calls,"offline restart reuses snapshots");
  LabRecord legacy=record("3");offline(legacy);Watch.current=library;int opens=SmartRouter.opens;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Lab.drain();check(SmartRouter.opens==opens&&LabUi.last.contains("联网")&&LabStore.offline(c,legacy),"legacy local media preserved when native metadata is missing");
  android.net.ConnectivityManager.connected=true;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("3")),"online repair of missing selected metadata");
  Watch.current=library;LabRecord noPersist=record("4");NativeJson.fail=true;LabNativeLibrary.open(library,Arrays.asList(noPersist),"4",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("4"))&&LabStore.nativePost(c,"one","4",Version.TIKTOK).isEmpty(),"fresh native model plays even if optional persistence fails");NativeJson.fail=false;
  Watch.current=library;List<LabRecord> many=new ArrayList<>();for(int i=10;i<51;i++)many.add(record(""+i));calls=DetailFeedServiceImpl.singleCalls;LabNativeLibrary.open(library,many,"50",0);Lab.drain();check(DetailFeedServiceImpl.singleCalls==calls+1&&DetailFeedServiceImpl.calls==0,"large list still requests only the selected video");model=bind();check(ids(model).equals(Arrays.asList("50")),"unavailable neighbors do not block selected video");
  Watch.current=library;LabRecord slow=record("70");DetailApi.block=true;DetailApi.ignoreCancel=true;DetailApi.entered=new CountDownLatch(1);DetailApi.release=new CountDownLatch(1);LabNativeLibrary.open(library,Arrays.asList(slow),"70",0);check(DetailApi.entered.await(2,TimeUnit.SECONDS),"cancellable host call entered");
  opens=SmartRouter.opens;AlertDialog.last.cancel.onCancel(AlertDialog.last);check(!AlertDialog.last.shown,"cancel dismisses loading immediately");
  long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(DetailApi.cancelled==0&&System.nanoTime()<until)Thread.sleep(5);check(DetailApi.cancelled>0,"real native Call.cancel invoked");
  LabNativeLibrary.open(library,Arrays.asList(a),"1",0);until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);while(SmartRouter.opens==opens&&System.nanoTime()<until){Thread.sleep(5);Lab.MAIN.drain();}check(SmartRouter.opens==opens+1,"cancelled stubborn request cannot block another cached open");
  DetailApi.block=false;DetailApi.release.countDown();Lab.drain();check(SmartRouter.opens==opens+1,"late cancelled response cannot open a page");
  Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);Lab.drain();Watch.current=SmartRouter.target;int restored=Lab.opens;Lab.MAIN.expire();check(Lab.opens==restored+1&&SmartRouter.target.finishing,"route without model binding times out and restores library");
  Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);Lab.drain();bind();LabNativeLibrary.accountChanged();check(!LabNativeLibrary.owns(Watch.current),"account switch invalidates native session");
  Watch.current=library;LabRecord timeout=record("71");DetailApi.block=true;DetailApi.ignoreCancel=false;DetailApi.entered=new CountDownLatch(1);DetailApi.release=new CountDownLatch(1);Lab.MAIN.timers.clear();LabNativeLibrary.open(library,Arrays.asList(timeout),"71",0);check(DetailApi.entered.await(2,TimeUnit.SECONDS),"timeout request entered");int beforeTimeout=SmartRouter.opens;Lab.MAIN.expire();check(!AlertDialog.last.shown&&LabUi.last.contains("超时"),"deadline ends loading and reports timeout");Lab.drain();check(SmartRouter.opens==beforeTimeout,"timed out response cannot open a late page");DetailApi.block=false;
  Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);Watch.current=null;Lab.drain();check(SmartRouter.opens==beforeTimeout,"background origin cannot receive a late route");
  Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);LabStore.delete(c,"one","1");record("1");Lab.drain();check(LabStore.nativePost(c,"one","1",Version.TIKTOK).isEmpty(),"delete and recreate cannot receive an old metadata write");
  Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(b),"2",0);Lab.drain();bind();
  LabPlayback.playing="2";LabNativeLibrary.progress(null,"2");Activity deletingHost=Watch.current;LabPanels.visible=true;
  LabNativeLibrary.recordsRemoved("one",Collections.singleton("unrelated"));check(LabNativeLibrary.owns(deletingHost),"deleting an unrelated record retains the active queue");
  LabNativeLibrary.recordsRemoved("one",Collections.singleton("2"));check(deletingHost.finishing&&!LabNativeLibrary.owns(deletingHost),"deleting a queued record while managing closes the stale native page");
 }
}'''
