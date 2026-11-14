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
            'Factory.smali': '.class public Lcom/ss/android/ugc/aweme/detail/platform/DetailPageComponent;\n.super Ljava/lang/Object;\n.method public onViewCreated(Landroid/view/View;Landroid/os/Bundle;)V\n    .registers 14\n    sget-object v4, LX/0lEv;->LIZ:LX/0sN6;\n    invoke-virtual {p0, v4}, Lcom/ss/android/ugc/aweme/detail/platform/DetailPageComponent;->Tp(LX/0sN6;)LX/1Cow;\n    sget-object v0, LX/0lEv;->LIZ:LX/0sN6;\n    return-void\n.end method\n.method public Tp(LX/0sN6;)LX/1Cow;\n    .registers 5\n    const/4 v0, 0x0\n    return-object v0\n.end method\n',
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
            for name in fixtures:
                text = (pathlib.Path(directory) / name).read_text()
                self.assertIn('if-eqz v0, :mi_library_original', text)
                self.assertIn(':mi_library_original\n    const/4 v0, 0x0', text)
            self.assertEqual(rewrite_anchored(directory), {'native library model': 1})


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
            'X/Alk4.java': '''package X;public class Alk4 extends AsN6{public java.util.List<?> posts;public Alk4(java.util.List<?> values){posts=new java.util.ArrayList<>(values);}public boolean isHasMore(){return false;}public void loadMoreList(Object... args){}}''',
            'X/AQMo.java': '''package X;public class AQMo{public AsN6 model;public AQMo(AsN6 value){model=value;}}''',
            'mi/tiktokmi/Test.java': HARNESS,
        }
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
                for old, new in ((b'X/Alk4', b'X/0lk4'), (b'X/AsN6', b'X/0sN6'), (b'X/AQMo', b'X/0QMo')):
                    data = data.replace(old, new)
                file.write_bytes(data)
            for old, new in (('Alk4', '0lk4'), ('AsN6', '0sN6'), ('AQMo', '0QMo')):
                (work / f'X/{old}.class').rename(work / f'X/{new}.class')
            run = subprocess.run(['java', '-cp', directory, 'mi.tiktokmi.Test', str(work / 'app')], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


HARNESS = r'''package mi.tiktokmi;
import java.util.*;import java.io.*;import com.ss.android.ugc.aweme.feed.model.*;import com.ss.android.ugc.aweme.DetailFeedServiceImpl;import com.bytedance.router.SmartRouter;import android.app.*;
public class Test{
 public static class OfflineComponent{Object post;OfflineComponent(Object p){post=p;}public OfflineComponent Bc(){return this;}public Object LJII(){return post;}}
 public static class Component{public Activity LLJZ;Component(Activity activity){LLJZ=activity;}}
 static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
 static LabRecord record(String id)throws Exception{LabRecord r=new LabRecord();r.scope=LabPlayback.owner;r.id=id;r.title="saved";r.sources.add("https://video.test/"+id);return LabStore.remember(new android.content.Context(),r);}
 static void offline(LabRecord r)throws Exception{java.nio.file.Files.write(LabStore.video(new android.content.Context(),r).toPath(),new byte[]{1,2,3});}
 static X.Alk4 bind(){Watch.current=SmartRouter.target;Object supplied=LabNativeLibrary.model(new Component(Watch.current),null);check(supplied instanceof X.Alk4,"native page receives the same model before operator creation");Object operator=LabNativeLibrary.operator(new Component(Watch.current));check(operator instanceof X.AQMo,"native operator created");LabNativeLibrary.resumed(Watch.current);check(((X.AQMo)operator).model==supplied,"page initial items and operator share the same queue");return (X.Alk4)((X.AQMo)operator).model;}
 static List<String> ids(X.Alk4 model){List<String> ids=new ArrayList<>();for(Object post:model.posts)ids.add(((Aweme)post).getAid());return ids;}
 public static void main(String[] args)throws Exception{
  android.content.Context.root=new File(args[0]);android.content.Context c=new android.content.Context();LabActivity library=new LabActivity();Watch.current=library;
  LabRecord a=record("1"),b=record("2");offline(b);List<LabRecord> rows=new ArrayList<>(Arrays.asList(a,b));
  LabNativeLibrary.open(library,rows,"2",3500);rows.clear();Lab.drain();check(SmartRouter.opens==1,"opens host route once after preparing frozen queue");
  X.Alk4 model=bind();check(ids(model).equals(Arrays.asList("1","2")),"native API ordering does not change library ordering");check(!model.isHasMore(),"fixed native model has no recommendations");
  Aweme online=(Aweme)model.posts.get(0),local=(Aweme)model.posts.get(1);
  check(LabNativeLibrary.source(online.getVideo())==null,"online media uses original engine source");
  VideoUrlModel address=(VideoUrlModel)LabNativeLibrary.source(local.getVideo());check(address!=null&&address.urls.get(0).startsWith("file:///"),"offline media resolves to local file");
  check(local.getVideo().getPlayAddr().urls.get(0).startsWith("https://"),"native metadata and global video model stay untouched");
  check(local.json.optLong("digg_count",0)==42,"fresh native interaction data remains attached");
  check(LabNativeLibrary.source(new Video())==null,"unrelated native player is never redirected");
  Object unrelated=new Object();check(LabNativeLibrary.model(new Component(new Activity()),unrelated)==unrelated,"ordinary native initial model remains untouched");
  check(LabNativeLibrary.operator(new Component(new Activity()))==null,"ordinary detail feed keeps its own operator");
  new java.io.FileOutputStream(OfflineComments.archive("one","2")).close();OfflineComments.active=new java.lang.ref.WeakReference<>(new OfflineComponent(local));
  check(!OfflineComments.eligible("2"),"library native comments never substitute saved comments for network responses");
  Activity nativePage=Watch.current;Watch.current=new Activity();check(OfflineComments.eligible("2"),"original native offline cache policy remains isolated");check(LabNativeLibrary.source(local.getVideo())==null,"other foreground page cannot reuse the local override");Watch.current=nativePage;
  LabPlayback.playing="2";LabNativeLibrary.progress(null,"1");check(LabPlayback.position==0,"seek waits for selected video");LabNativeLibrary.progress(null,"2");check(LabPlayback.position==3500,"summary timestamp reaches native player");
  LabNativeLibrary.progress(null,"2");check(LabNativeLibrary.returnTo(library,"2",4200)&&library.starts==1,"summary returns to native detail instead of main feed");
  nativePage.changing=true;LabNativeLibrary.destroyed(nativePage);Activity recreated=new Activity();recreated.intent=nativePage.intent;check(LabNativeLibrary.operator(new Component(recreated))!=null,"configuration recreation reuses same native model");
  check(!LabStore.nativePost(c,"one","2",Version.TIKTOK).isEmpty(),"full original metadata persisted");check(LabStore.nativePost(c,"one","2","next-version").isEmpty(),"host-version mismatch safely rejects native snapshot");
  android.net.ConnectivityManager.connected=false;Watch.current=library;int calls=DetailFeedServiceImpl.calls;LabNativeLibrary.open(library,Arrays.asList(a,b),"2",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("1","2"))&&DetailFeedServiceImpl.calls==calls,"offline restart uses stored metadata without requests");
  android.net.ConnectivityManager.connected=true;NativeJson.fail=true;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("1")),"invalid live snapshot falls back to intact cached metadata");NativeJson.fail=false;
  LabRecord uncached=record("4");NativeJson.failDecode=true;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(uncached),"4",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("4")),"fresh native object plays even if persistence cannot round trip");NativeJson.failDecode=false;
  DetailFeedServiceImpl.empty=true;Watch.current=library;int singleCalls=DetailFeedServiceImpl.singleCalls;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);Lab.drain();model=bind();check(DetailFeedServiceImpl.singleCalls==singleCalls+1&&ids(model).equals(Arrays.asList("1")),"missing selected batch entry retries host single detail API");DetailFeedServiceImpl.empty=false;
  android.net.ConnectivityManager.connected=false;
  LabRecord legacy=record("3");offline(legacy);Watch.current=library;int beforeLegacy=SmartRouter.opens;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Lab.drain();check(SmartRouter.opens==beforeLegacy&&LabUi.last.contains("联网")&&LabStore.offline(c,legacy),"pre-upgrade media survives and missing native metadata gets an actionable message");
  android.net.ConnectivityManager.connected=true;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Lab.drain();model=bind();check(ids(model).equals(Arrays.asList("3")),"old records acquire native metadata on first online open");
  android.net.ConnectivityManager.connected=false;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Lab.drain();model=bind();check(LabNativeLibrary.source(((Aweme)model.posts.get(0)).getVideo())!=null,"upgraded old record now works offline without another request");
  int opens=SmartRouter.opens;Watch.current=library;LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);AlertDialog.last.cancel.onCancel(AlertDialog.last);Lab.drain();check(SmartRouter.opens==opens,"cancelled loader cannot open a late page");
  LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);Watch.current=null;Lab.drain();check(SmartRouter.opens==opens,"background loading cannot open a late activity");Watch.current=library;
  LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);LabPlayback.owner="two";LabNativeLibrary.accountChanged();Lab.drain();check(SmartRouter.opens==opens,"account switch rejects queued open");
  LabPlayback.owner="one";LabNativeLibrary.open(library,Arrays.asList(legacy),"3",0);LabStore.delete(c,"one","3");record("3");Lab.drain();check(SmartRouter.opens==opens,"delete and recreate prevents a delayed open");
  check(LabStore.nativePost(c,"one","3",Version.TIKTOK).isEmpty(),"deletion removes native metadata with record");
  Lab.accept=false;LabNativeLibrary.open(library,Arrays.asList(a),"1",0);check(!AlertDialog.last.shown,"rejected background work dismisses loading UI");Lab.accept=true;
  Activity expired=new Activity();expired.intent=nativePage.intent;Object empty=LabNativeLibrary.operator(new Component(expired));Lab.MAIN.drain();check(expired.finishing&&empty instanceof X.AQMo&&ids((X.Alk4)((X.AQMo)empty).model).isEmpty(),"expired session closes without consuming another feed model");
 }
}'''
