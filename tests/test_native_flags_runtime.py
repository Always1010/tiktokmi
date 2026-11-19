import pathlib,unittest,tempfile,subprocess,shutil
import sys
ROOT=pathlib.Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT))
from tiktokmi import dexpatch
class NativeFlagsTests(unittest.TestCase):
 def test_windows_case_collision_suffix_is_patched(self):
  with tempfile.TemporaryDirectory() as folder:
   file=pathlib.Path(folder)/'09tK.1.smali'
   file.write_text('.class public final LX/09tK;\n.super Ljava/lang/Object;\n.method public final LIZJ(ILjava/lang/String;ZZ)Z\n    .registers 13\n    const/4 v0, 0x0\n    return v0\n.end method\n',encoding='utf-8')
   self.assertEqual({dexpatch.FLAG_LABEL:1},dexpatch.rewrite_flag_reader(folder))
   self.assertIn('invoke-static/range {p2 .. p2}, Lmi/tiktokmi/Flags;->forcedBoolean(Ljava/lang/String;)Ljava/lang/Boolean;',file.read_text())
 def test_a_reader_with_no_register_to_spare_stops_the_build(self):
  with tempfile.TemporaryDirectory() as folder:
   file=pathlib.Path(folder)/'09tK.smali'
   file.write_text('.class public final LX/09tK;\n.super Ljava/lang/Object;\n.method public final LJIILIIL(IJLjava/lang/String;Z)J\n    .registers 7\n    return-wide p2\n.end method\n',encoding='utf-8')
   with self.assertRaises(RuntimeError):dexpatch.rewrite_flag_reader(folder)
 def test_feed_heart_tint_uses_heart_hook_before_generic_accent(self):
  with tempfile.TemporaryDirectory() as folder:
   file=pathlib.Path(folder)/'0HCj.smali'
   file.write_text('.class public LX/0HCj;\n.super Ljava/lang/Object;\n.method public tint(Lcom/bytedance/tux/icon/TuxIconView;I)V\n .registers 3\n invoke-virtual {p1, p2}, Lcom/bytedance/tux/icon/TuxIconView;->setTintColor(I)V\n return-void\n.end method\n',encoding='utf-8')
   anchored=dexpatch.rewrite_anchored(folder)
   accent=dexpatch.rewrite_accent(folder)
   changed=file.read_text()
   self.assertEqual(1,anchored['TuxIconView->setTintColor (in the class marked LX/0HCj;)'])
   self.assertEqual(0,accent.get('TuxIconView->setTintColor(I)V',0))
   self.assertIn('Heart;->setTintColor(Lcom/bytedance/tux/icon/TuxIconView;I)V',changed)
   self.assertNotIn('Accent;->setTintColor',changed)
 def test_background_preference_reads_are_scoped_and_idempotent(self):
  code='''.class public final LX/RenamedBackgroundSettings;
.super Ljava/lang/Object;
.method public static enabled(Lcom/bytedance/keva/Keva;)Z
 .registers 3
 const-string v0, "long_term_bg_play_enable"
 const/4 v1, 0x0
 invoke-virtual {p0, v0, v1}, Lcom/bytedance/keva/Keva;->getBoolean(Ljava/lang/String;Z)Z
 move-result v1
 return v1
.end method
.method public static managerEnabled(Lcom/bytedance/keva/Keva;Ljava/lang/String;Z)Z
 .registers 3
 invoke-virtual/range {p0 .. p2}, Lcom/bytedance/keva/Keva;->getBoolean(Ljava/lang/String;Z)Z
 move-result p0
 return p0
.end method
'''
  with tempfile.TemporaryDirectory() as folder:
   native=pathlib.Path(folder)/'native.smali';native.write_text(code)
   unrelated=pathlib.Path(folder)/'other.smali';other=code.replace('long_term_bg_play_enable','other_preference');unrelated.write_text(other)
   counts=dexpatch.rewrite_anchored(folder)
   self.assertEqual(2,counts[dexpatch.BACKGROUND_LABEL])
   changed=native.read_text()
   target='Lmi/tiktokmi/BackgroundPlayback;->getBoolean(Lcom/bytedance/keva/Keva;Ljava/lang/String;Z)Z'
   self.assertIn('invoke-static {p0, v0, v1}, '+target,changed)
   self.assertIn('invoke-static/range {p0 .. p2}, '+target,changed)
   self.assertEqual(other,unrelated.read_text())
   self.assertEqual({},dexpatch.rewrite_anchored(folder))
   self.assertIn(target,dexpatch.rewrite_targets())
 def test_live_background_mode_and_non_resuming_stop_bridge(self):
  mode='''.class public final LX/08gb;
.super Ljava/lang/Object;
.method public static LIZ()I
 .registers 1
 sget-object v0, LX/08gb;->LIZ:LX/01SE;
 invoke-interface {v0}, LX/01SE;->getValue()Ljava/lang/Object;
 move-result-object v0
 check-cast v0, Ljava/lang/Number;
 invoke-virtual {v0}, Ljava/lang/Number;->intValue()I
 move-result v0
 return v0
.end method
'''
  service='.class public final '+dexpatch.BACKGROUND_SERVICE+'\n.super Ljava/lang/Object;\n'
  manager='''.class public final LX/1KNj;
.super Ljava/lang/Object;
.field public static volatile LJIIL:LX/1KNj;
.method public final LIZIZ()V
 .registers 1
 return-void
.end method
'''
  with tempfile.TemporaryDirectory() as folder:
   room=pathlib.Path(folder)
   (room/'X').mkdir()
   gate=room/'X/08gb.smali';gate.write_text(mode)
   native=room/'com/ss/android/ugc/aweme/backgroundplay/service/BackgroundPlayServiceImpl.smali'
   native.parent.mkdir(parents=True);native.write_text(service)
   (room/'X/1KNj.smali').write_text(manager)
   counts=dexpatch.rewrite_background_switch(folder)
   self.assertEqual({dexpatch.BACKGROUND_MODE_LABEL:1,dexpatch.BACKGROUND_STOP_LABEL:1},counts)
   changed=gate.read_text()
   self.assertLess(changed.index('->intValue()I'),changed.index('BackgroundPlayback;->mode(I)I'))
   stop=native.read_text()
   self.assertIn('if-eqz v0, :margyt_bg_done',stop)
   self.assertIn('const/4 v1, 0x0\n    invoke-static {v1}, '+dexpatch.BACKGROUND_MEDIA_STOP,stop)
   self.assertLess(stop.index(dexpatch.BACKGROUND_PAUSE_LOOP),stop.index(dexpatch.BACKGROUND_MEDIA_STOP))
   self.assertLess(stop.index(dexpatch.BACKGROUND_MEDIA_STOP),stop.index(dexpatch.BACKGROUND_MANAGER+'->LIZIZ()V'))
   self.assertEqual({},dexpatch.rewrite_background_switch(folder))
   native.write_text(service);(room/'X/1KNj.smali').write_text(manager.replace('LIZIZ()V','renamed()V'))
   with self.assertRaisesRegex(RuntimeError,'teardown has moved'):
    dexpatch.rewrite_background_switch(folder)

 def test_background_loop_hooks_are_scoped_to_the_native_handoff(self):
  media='''.class public final LX/0qf1;
.super Ljava/lang/Object;
.field public static LIZLLL:LX/0qf8;
.method public static final LIZJ(LX/0qf8;)V
    .registers 3
    const/4 v0, 0x0
    const/4 v1, 0x0
    invoke-interface {v0, v1}, LX/0qUa;->setLoop(Z)V
    return-void
.end method
.method public static LIZIZ(Z)V
    .registers 2
    const/4 v0, 0x0
    invoke-interface {v0}, LX/0qUa;->resume()V
    return-void
.end method
'''
  pause='''.method public final onPlayPause(Ljava/lang/String;)V
    .registers 4
    iget-object v0, p0, LX/0qez;->LL:LX/0qf0;
    const/4 v1, 0x1
    invoke-virtual {v0, v1}, LX/0qf0;->LIZLLL(I)V
    return-void
.end method
'''
  end='''.class public final LX/0qez;
.super Ljava/lang/Object;
.field public final LL:LX/0qf0;
.method public final onPlayCompleted(Ljava/lang/String;)V
    .registers 5
    sget-object v0, LX/0qf1;->LIZ:LX/0qf1;
    iget-object v0, p0, LX/0qez;->LL:LX/0qf0;
    iget-object v1, v0, LX/0qf0;->LIZ:LX/0qUa;
    const/4 v2, 0x0
    invoke-interface {v1, v2}, LX/0qUa;->seek(F)V
    const/4 v1, 0x6
    invoke-virtual {v0, v1}, LX/0qf0;->LIZLLL(I)V
    return-void
.end method
'''
  with tempfile.TemporaryDirectory() as folder:
   room=pathlib.Path(folder)/'X'
   room.mkdir()
   controller=room/'0qf1.smali'
   listener=room/'0qez.smali'
   collided_controller=media.replace('LIZLLL:LX/0qf8;', 'LIZLLL:Ljava/lang/Object;')
   collided_listener=end.replace('LL:LX/0qf0;\n.method', 'LL:Ljava/lang/Object;\n.method')+pause
   controller.write_text(collided_controller)
   listener.write_text(collided_listener)
   self.assertEqual({},dexpatch.rewrite_background_loop(folder))
   self.assertEqual(collided_controller,controller.read_text())
   self.assertEqual(collided_listener,listener.read_text())
   controller.write_text(media)
   listener.write_text(end+pause)
   self.assertEqual(dict.fromkeys(dexpatch.BACKGROUND_LOOP_LABELS,1),dexpatch.rewrite_background_loop(folder))
   patched=controller.read_text()
   self.assertIn('invoke-static {v0, v1, p0}, LX/0qf1;->margytSetBackgroundLoop',patched)
   self.assertIn('instance-of v0, p2, LX/0HlW;',patched)
   self.assertIn('invoke-static {v0}, LX/0qf1;->margytResumeAfterBackground',patched)
   callback=listener.read_text()
   self.assertIn('if-eqz v0, :margyt_native_completion\n    return-void',callback)
   self.assertEqual(end[end.index('    sget-object'):]+pause,callback.split('    :margyt_native_completion\n')[1])
   self.assertEqual({},dexpatch.rewrite_background_loop(folder))
   self.assertIn(dexpatch.BACKGROUND_REPEAT_START,dexpatch.rewrite_targets())
   self.assertIn(dexpatch.BACKGROUND_REPEAT_CHECK,dexpatch.rewrite_targets())

 @unittest.skipUnless(shutil.which('javac'),'JDK required')
 def test_the_table_of_answers_follows_the_switches(self):
  sources={
   'mi/tiktokmi/FlagObjects.java':'package mi.tiktokmi;class FlagObjects{static Object build(String j,Class<?> t){return null;}}',
   'android/content/Context.java':'package android.content;import java.util.*;public class Context {public static int MODE_PRIVATE=0;public static Map<String,SharedPreferences> files=new HashMap<>();public SharedPreferences getSharedPreferences(String n,int m){return files.get(n);}}',
   'android/content/SharedPreferences.java':'package android.content;import java.util.*;public interface SharedPreferences {boolean getBoolean(String k,boolean d);int getInt(String k,int d);Map<String,?> getAll();Editor edit();interface Editor {Editor putBoolean(String k,boolean v);Editor putInt(String k,int v);Editor putLong(String k,long v);Editor putFloat(String k,float v);Editor putString(String k,String v);Editor remove(String k);Editor clear();void apply();}}',
   'com/bytedance/ies/abmock/SettingsManager.java':'package com.bytedance.ies.abmock;public class SettingsManager {public static boolean LIZ(String k,boolean v){return v;}public static int LJ(String k,int v){return v;}public static long LJFF(String k,long v){return v;}public static String LJI(String k,String v){return v;}public static float LIZJ(String k,float v){return v;}public static double LIZIZ(String k,double v){return v;}}',
   'mi/tiktokmi/Margy.java':'package mi.tiktokmi;class Margy {static String PREFS="test";static android.content.Context context(){return new android.content.Context();}}',
   'mi/tiktokmi/Feed.java':'package mi.tiktokmi;class Feed {static boolean isEnabled(){return false;}}',
   'mi/tiktokmi/DevMode.java':'package mi.tiktokmi;class DevMode {static boolean on;static boolean isOn(){return on;}}',
   'mi/tiktokmi/Diary.java':'package mi.tiktokmi;class Diary {static void note(String line){}static void detail(String line){}}',
   'mi/tiktokmi/FlagGuard.java':'package mi.tiktokmi;class FlagGuard {static boolean allows(){return true;}static void again(){}}',
   'mi/tiktokmi/Flags.java':(ROOT/'inject/java/mi/tiktokmi/Flags.java').read_text(encoding='utf-8'),
   'mi/tiktokmi/BackgroundPlayback.java':(ROOT/'inject/java/mi/tiktokmi/BackgroundPlayback.java').read_text(encoding='utf-8'),
   'com/bytedance/keva/Keva.java':(ROOT/'inject/stubs/com/bytedance/keva/Keva.java').read_text(encoding='utf-8'),
   'mi/tiktokmi/Version.java':'package mi.tiktokmi;class Version{static boolean LITE=false;}',
   'android/os/Looper.java':'package android.os;public class Looper{static final Looper MAIN=new Looper();public static boolean main=true;public static Looper getMainLooper(){return MAIN;}public static Looper myLooper(){return main?MAIN:null;}}',
   'android/os/Handler.java':'package android.os;public class Handler{public static java.util.List<Runnable> queue=new java.util.ArrayList<>();public Handler(Looper l){}public boolean post(Runnable r){queue.add(r);return true;}public static void drain(){Looper.main=true;for(Runnable r:new java.util.ArrayList<Runnable>(queue))r.run();queue.clear();}}',
   'com/ss/android/ugc/aweme/backgroundplay/service/BackgroundPlayServiceImpl.java':'package com.ss.android.ugc.aweme.backgroundplay.service;public class BackgroundPlayServiceImpl{public static int stops;public static void margytStopBackground(){stops++;}}',
   'mi/tiktokmi/FlagHarness.java':"""package mi.tiktokmi;import android.content.*;import java.util.*;public class FlagHarness {
    static class Prefs implements SharedPreferences,SharedPreferences.Editor {Map<String,Object> values=new HashMap<>();public boolean getBoolean(String k,boolean d){return values.containsKey(k)?(Boolean)values.get(k):d;}public int getInt(String k,int d){return values.containsKey(k)?(Integer)values.get(k):d;}public Map<String,?> getAll(){return new HashMap<String,Object>(values);}public Editor edit(){return this;}public Editor putBoolean(String k,boolean v){values.put(k,v);return this;}public Editor putInt(String k,int v){values.put(k,v);return this;}public Editor putLong(String k,long v){values.put(k,v);return this;}public Editor putFloat(String k,float v){values.put(k,v);return this;}public Editor putString(String k,String v){values.put(k,v);return this;}public Editor remove(String k){values.remove(k);return this;}public Editor clear(){values.clear();return this;}public void apply(){}}
    static void check(boolean v,String what){if(!v)throw new AssertionError(what);}
    public static void main(String[]args){
     Context.files.put("test",new Prefs());Context.files.put(Flags.OVERRIDES,new Prefs());
     check(Flags.forcedInt("audio_comment_publish")==1,"voice comments are on until switched off");
     Flags.set(Flags.KEY_VOICE,false);check(Flags.forcedInt("audio_comment_publish")==1,"and stay on: only the new profile is a choice now");
     check(Flags.forcedInt("unrelated")==null&&Flags.forcedBoolean("unrelated")==null,"a flag nobody named is TikTok's");
     check(!Flags.isOn(Flags.KEY_BACKGROUND)&&Flags.forcedInt("background_play_enable")==null,"background playback is opt-in; off preserves the native experiment");
     check(BackgroundPlayback.mode(1)==1&&BackgroundPlayback.mode(0)==0,"off preserves the cached native mode");
     Object nativeSession=new Object();
     check(!BackgroundPlayback.repeatOnHandoff(nativeSession),"native opt-in alone does not repeat");
     final int[] reads={0};
     com.bytedance.keva.Keva nativePrefs=new com.bytedance.keva.Keva(){public boolean getBoolean(String key,boolean fallback){reads[0]++;return fallback;}};
     check(!BackgroundPlayback.getBoolean(nativePrefs,"long_term_bg_play_enable",false),"off preserves a native opt-out");
     check(BackgroundPlayback.getBoolean(nativePrefs,"long_term_bg_play_enable",true),"off preserves a native opt-in");
     Flags.set(Flags.KEY_BACKGROUND,true);
     check(Flags.isOn(Flags.KEY_BACKGROUND)&&BackgroundPlayback.mode(1)==2&&BackgroundPlayback.mode(0)==2,"on immediately overrides an already cached native mode");
     check(!BackgroundPlayback.isRepeatingFeed(nativeSession),"enabling does not arm an already playing native session");
     String session=new String("same video");
     check(BackgroundPlayback.repeatOnHandoff(session)&&BackgroundPlayback.isRepeatingFeed(session),"own feed handoff repeats");
     String nextSession=new String("same video");
     check(!BackgroundPlayback.isRepeatingFeed(nextSession),"a new session of the same video does not inherit the previous handoff");
     check(BackgroundPlayback.repeatOnHandoff(nextSession)&&!BackgroundPlayback.isRepeatingFeed(session),"replacing the handoff rejects the old one");
     check(Flags.forcedInt("background_play_enable")==null&&Flags.flag("background_play_enable",1)==1,"the native experiment cache is never overwritten with the mod's mode");
     Flags.forget();check(BackgroundPlayback.mode(0)==2,"the choice survives rebuilding the flag cache");
     check(com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==0,"enabling never restarts a manually paused video");
     int before=reads[0];
     check(BackgroundPlayback.getBoolean(nativePrefs,"long_term_bg_play_enable",false)&&reads[0]==before,"on overrides the native opt-in without writing its preferences");
     check(!BackgroundPlayback.getBoolean(nativePrefs,"unrelated",false)&&BackgroundPlayback.getBoolean(nativePrefs,"unrelated",true)&&reads[0]==before+2,"unrelated preferences retain their original values and defaults");
     RuntimeException failure=new RuntimeException("native read failed");
     com.bytedance.keva.Keva broken=new com.bytedance.keva.Keva(){public boolean getBoolean(String key,boolean fallback){throw failure;}};
     try{BackgroundPlayback.getBoolean(broken,"unrelated",false);throw new AssertionError("native exception swallowed");}catch(RuntimeException e){check(e==failure,"original exception is preserved");}
     Flags.set(Flags.KEY_BACKGROUND,false);
     check(!Flags.isOn(Flags.KEY_BACKGROUND)&&Flags.forcedInt("background_play_enable")==null&&Flags.flag("background_play_enable",7)==7,"off clears the override and restores the native experiment");
     check(!BackgroundPlayback.repeatOnHandoff(new Object())&&!BackgroundPlayback.isRepeatingFeed(nextSession),"a native handoff with Mi disabled clears the repeat claim");
     check(!BackgroundPlayback.getBoolean(nativePrefs,"long_term_bg_play_enable",false),"off restores the unchanged native preference");
     check(BackgroundPlayback.mode(1)==1&&com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==1,"off immediately restores the original mode and ends the active native session");
     Flags.set(Flags.KEY_BACKGROUND,false);
     check(com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==1,"an unchanged off setting leaves native sessions alone");
     Flags.set(Flags.KEY_BACKGROUND,true);android.os.Looper.main=false;Flags.set(Flags.KEY_BACKGROUND,false);
     check(com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==1&&android.os.Handler.queue.size()==1,"off-thread updates schedule teardown on the UI thread");
     Flags.set(Flags.KEY_BACKGROUND,true);android.os.Handler.drain();
     check(BackgroundPlayback.mode(1)==2&&com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==1,"a rapid re-enable cancels stale queued teardown");
     Flags.set(Flags.KEY_BACKGROUND,false);
     check(com.ss.android.ugc.aweme.backgroundplay.service.BackgroundPlayServiceImpl.stops==2,"the next disable still stops without restarting the process");
     check(Flags.forcedInt("long_press_speed_up_lock")==0,"the speed lock is off to begin with, and answered as off");
     Flags.set(Flags.KEY_SPEED_LOCK,true);check(Flags.forcedInt("long_press_speed_up_lock")==1,"and on when chosen");
     check(Flags.forcedInt("tt_comment_repost")==1&&Flags.forcedInt("enable_self_repost")==1,"reposts are simply on");
     check(Flags.forcedInt("camera_teleprompter_mode")==1&&Flags.forcedString("studio_selfie_fill_light_config").contains("support_selfie_light_adjust"),"the teleprompter and the coloured front flash");
     check(Flags.forcedInt("comment_multi_photo_group")==2&&Flags.forcedBoolean("studio_publish_limit_hashtag_switch")==Boolean.FALSE,"several photos in a comment and no hashtag limit");
     Flags.set(Flags.KEY_COMMENT_REPOST,true);Flags.set(Flags.KEY_SELF_REPOST,true);
     check(Flags.forcedInt("tt_comment_repost")==1&&Flags.forcedInt("tt_comment_repost_interaction")==1&&Flags.forcedInt("tt_audio_comment_repost")==1&&Flags.forcedInt("enable_self_repost")==1,"and on when asked for");
     check(Flags.forcedInt("profile_left_align")==1,"the new profile is on for everybody");
     Flags.set(Flags.KEY_NEW_PROFILE,false);check(Flags.forcedInt("profile_left_align")==0,"and off is the old one");Flags.set(Flags.KEY_NEW_PROFILE,true);
     check(Flags.forcedBoolean("profile_left_align")==Boolean.TRUE&&Flags.forcedLong("profile_left_align")==1L&&Flags.forcedString("profile_left_align")==null,"a number is read as whatever the reader wanted");
     Flags.Known flag=new Flags.Known("some_flag","BOOLEAN",Boolean.FALSE),wide=new Flags.Known("a_double","DOUBLE",0d),lock=new Flags.Known("profile_left_align","INT",0);
     Flags.override(flag,Boolean.TRUE);Flags.override(wide,Flags.parse(wide,"1,5"));Flags.override(lock,Flags.parse(lock,"7"));
     check(Flags.forcedBoolean("some_flag")==null&&Flags.forcedInt("profile_left_align")==1,"a developer's answers wait for the developer switch");
     DevMode.on=true;Flags.forget();
     check(Flags.forcedBoolean("some_flag")==Boolean.TRUE&&Flags.forcedInt("some_flag")==1&&Flags.forcedDouble("a_double")==1.5&&Flags.forcedInt("profile_left_align")==7,"and beat a switch once it is on");
     Flags.override(flag,null);check(Flags.forcedBoolean("some_flag")==null&&Flags.overrides().size()==2,"one can be let go");
     Flags.clearOverrides();check(Flags.forcedInt("profile_left_align")==1&&Flags.overrides().isEmpty(),"or all of them");
     check(Flags.parse(flag,"yes")==null&&Flags.parse(lock,"1.5")==null&&Flags.parse(new Flags.Known("o","OBJECT",null),"x")==null,"what is not a value of the type is refused");
     check(Flags.flag("audio_comment_publish",5)==1&&Flags.flag("profile_left_align",0)==1,"the older reader is answered from the same table");
    }
   }"""
  }
  with tempfile.TemporaryDirectory() as folder:
   room=pathlib.Path(folder)
   __import__("android_doubles").with_mod(sources)
   for name,source in sources.items():
    file=room/name;file.parent.mkdir(parents=True,exist_ok=True);file.write_text(source,encoding='utf-8')
   built=subprocess.run(['javac','-source','8','-target','8','-encoding','UTF-8','-d',folder]+[str(room/name) for name in sources],capture_output=True,text=True);self.assertEqual(0,built.returncode,built.stderr)
   ran=subprocess.run(['java','-cp',folder,'mi.tiktokmi.FlagHarness'],capture_output=True,text=True);self.assertEqual(0,ran.returncode,ran.stderr)

