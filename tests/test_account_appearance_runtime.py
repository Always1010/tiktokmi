"""Execute actual account hooks, migration and the one set of appearance settings every account shares."""
import pathlib,shutil,subprocess,tempfile,unittest
ROOT=pathlib.Path(__file__).resolve().parents[1]
STUBS={
'mi/tiktokmi/FeedRail.java':'package mi.tiktokmi;class FeedRail{static void reloadSettings(){}}',
'android/content/SharedPreferences.java':'''package android.content;public interface SharedPreferences {java.util.Map<String,?> getAll();String getString(String k,String d);boolean getBoolean(String k,boolean d);int getInt(String k,int d);boolean contains(String k);Editor edit();interface Editor {Editor putString(String k,String v);Editor putBoolean(String k,boolean v);Editor putInt(String k,int v);Editor putLong(String k,long v);Editor putFloat(String k,float v);Editor remove(String k);void apply();}}''',
'android/content/Context.java':'''package android.content;public class Context {public static int MODE_PRIVATE=0;public java.io.File files;public java.util.Map<String,Memory> stores=new java.util.HashMap<>();public java.io.File getFilesDir(){return files;}public SharedPreferences getSharedPreferences(String n,int m){Memory p=stores.get(n);if(p==null){p=new Memory();stores.put(n,p);}return p;}
 public static class Memory implements SharedPreferences {java.util.Map<String,Object> values=new java.util.HashMap<>();public java.util.Map<String,?> getAll(){return new java.util.HashMap<>(values);}public String getString(String k,String d){return values.containsKey(k)?(String)values.get(k):d;}public boolean getBoolean(String k,boolean d){return values.containsKey(k)?(Boolean)values.get(k):d;}public int getInt(String k,int d){return values.containsKey(k)?(Integer)values.get(k):d;}public boolean contains(String k){return values.containsKey(k);}public Editor edit(){return new Editor(){java.util.Map<String,Object> writes=new java.util.HashMap<>();public Editor putString(String k,String v){writes.put(k,v);return this;}public Editor putBoolean(String k,boolean v){writes.put(k,v);return this;}public Editor putInt(String k,int v){writes.put(k,v);return this;}public Editor putLong(String k,long v){writes.put(k,v);return this;}public Editor putFloat(String k,float v){writes.put(k,v);return this;}public Editor remove(String k){writes.put(k,null);return this;}public void apply(){for(java.util.Map.Entry<String,Object> e:writes.entrySet())if(e.getValue()==null)values.remove(e.getKey());else values.put(e.getKey(),e.getValue());}};}}}''',
'android/os/Handler.java':'package android.os;public class Handler {public Handler(Looper l){}public static boolean queued;public static java.util.List<Runnable> jobs=new java.util.ArrayList<>();public void post(Runnable r){if(queued)jobs.add(r);else r.run();}}',
'android/os/Looper.java':'package android.os;public class Looper {public static Looper getMainLooper(){return null;}}',
'android/os/SystemClock.java':'package android.os;public class SystemClock {public static long uptimeMillis(){return 100000;}}',
'android/app/Activity.java':'package android.app;public class Activity {}',
'mi/tiktokmi/SettingsActivity.java':'package mi.tiktokmi;class SettingsActivity extends android.app.Activity {void accountAppearanceChanged(){}}',
'mi/tiktokmi/Screen.java':'package mi.tiktokmi;class Screen {static android.app.Activity now(){return null;}}',
'mi/tiktokmi/Margy.java':'package mi.tiktokmi;class Margy {static String PREFS="mod";static android.content.Context ctx;static android.content.Context context(){return ctx;}}',
'mi/tiktokmi/AppearanceColors.java':'package mi.tiktokmi;class AppearanceColors {static void reload(){}}',
'mi/tiktokmi/Fonts.java':'package mi.tiktokmi;class Fonts {static void reload(){}}',
'mi/tiktokmi/Themes.java':'package mi.tiktokmi;class Themes {static void forget(){}static void repaintVisible(){}}',
'mi/tiktokmi/Accent.java':'package mi.tiktokmi;class Accent {static void refreshLikeViews(){}}',
'mi/tiktokmi/LikeColors.java':'package mi.tiktokmi;class LikeColors {static void reload(){}}',
'mi/tiktokmi/Badge.java':'package mi.tiktokmi;class Badge {static void refreshProfiles(){}}',
'mi/tiktokmi/Plugins.java':'package mi.tiktokmi;class Plugins {static String uid;static void accountChanged(String value){uid=value;}}',
'mi/tiktokmi/Diary.java':'package mi.tiktokmi;class Diary {static java.util.List<String> said=new java.util.ArrayList<>();static void note(String value){if(value.startsWith("settings: one set"))said.add(value);else throw new AssertionError(value);}}',
'mi/tiktokmi/BioProof.java':'package mi.tiktokmi;class BioProof {static void recover(){}}',
'mi/tiktokmi/Avatars.java':'package mi.tiktokmi;class Avatars {static void rememberCurrent(com.ss.android.ugc.aweme.profile.model.User u){}}',
'com/ss/android/ugc/aweme/profile/model/User.java':'package com.ss.android.ugc.aweme.profile.model;public class User {public String uid,name,handle;public User(String u,String n,String h){uid=u;name=n;handle=h;}public String getUid(){return uid;}public String getNickname(){return name;}public String getUniqueId(){return handle;}}',
'com/ss/android/ugc/profile/platform/base/data/UserProfileInfo.java':'package com.ss.android.ugc.profile.platform.base.data;public class UserProfileInfo extends com.ss.android.ugc.aweme.profile.model.User {public UserProfileInfo(String u,String n,String h){super(u,n,h);}}',
'com/ss/android/ugc/aweme/IAccountUserService.java':'package com.ss.android.ugc.aweme;public interface IAccountUserService {String getCurUserId();String getCurSecUserId();com.ss.android.ugc.aweme.profile.model.User getCurUser();}',
}
STUBS['mi/tiktokmi/FeedRail.java']='package mi.tiktokmi;class FeedRail{static void reloadSettings(){}}'
STUBS['mi/tiktokmi/Lab.java']='package mi.tiktokmi;class Lab{static int changes;static void accountChanged(){changes++;}}'
STUBS['mi/tiktokmi/Version.java']='package mi.tiktokmi;class Version{static final boolean LITE=false,TEST=false;static final String MOD="0";}'
STUBS['mi/tiktokmi/FeedBlacklist.java']='package mi.tiktokmi;class FeedBlacklist{static void reload(){}}'
STUBS['mi/tiktokmi/PlayerTools.java']='package mi.tiktokmi;class PlayerTools{static void accountChanged(){} static void cancelSmooth(){}}'
STUBS['mi/tiktokmi/VideoActions.java']='package mi.tiktokmi;class VideoActions{static void accountChanged(){} static void bindNative(Object c){} static void selected(Object c,Object p){}}'
STUBS['mi/tiktokmi/ProfileLayout.java']='package mi.tiktokmi;class ProfileLayout{static void reload(){}}'
STUBS['mi/tiktokmi/MessageTimes.java']='package mi.tiktokmi;class MessageTimes{static void reload(){}}'
STUBS['mi/tiktokmi/ModNotifications.java']='package mi.tiktokmi;class ModNotifications{static void reload(){}}'
STUBS['mi/tiktokmi/Repost.java']='package mi.tiktokmi;class Repost{static void reload(){} static void anchor(Object c){} static boolean visibility(Object v,int value){return false;}static boolean replacing(Object v){return false;}}'

HARNESS='''package mi.tiktokmi;import android.content.*;import com.ss.android.ugc.aweme.profile.model.User;
public class AppearanceHarness {
 static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
 static class Service implements com.ss.android.ugc.aweme.IAccountUserService {User user;Service(User u){user=u;}public String getCurUserId(){return user==null?"":user.uid;}public String getCurSecUserId(){return "sec";}public User getCurUser(){return user;}}
 public static void main(String[] args)throws Exception {
  Context ctx=new Context();ctx.files=new java.io.File(args[0]);Margy.ctx=ctx;
  SharedPreferences legacy=ctx.getSharedPreferences("mod",0);
  legacy.edit().putString("account_id","111").putInt("accent",123).putBoolean("profile_gradient_on",true).putString("font","file").putString("profile_sync_token","secret").apply();
  check(!Account.identityKnown() && "111".equals(Account.id()),"stored identity is available before the native service answers");
  Account.getCurUserId(null);Account.getCurUser(null);check(!Account.identityKnown(),"absent service does not confirm identity");
  if(args.length>1&&args[1].equals("restored-guest")){
   legacy.edit().putBoolean("account_confirmed_guest",true).apply();
   check(Account.identityKnown()&&Account.liveId()==null&&"111".equals(Account.id()),"persisted confirmed logout survives process initialization without exposing cached owner as live");
   Account.getCurUser(new Service(new User("111","Name","name")));
   check("111".equals(Account.liveId())&&!legacy.getBoolean("account_confirmed_guest",true),"confirmed sign-in clears persisted guest state");return;
  }
  if(args.length>1){
   AccountAppearance.select(null);int previous=Lab.changes;
   if(args[1].equals("initial-logout-profile"))Account.getCurUser(new Service(null));
   else Account.getCurUserId(new Service(null){public String getCurUserId(){return null;}});
   check(Account.identityKnown()&&Account.liveId()==null&&"111".equals(Account.id()),"confirmed null logout preserves legacy stored identity separately");
   check(Lab.changes>previous,"first confirmed guest refreshes the lab even when appearance was already guest");
   previous=Lab.changes;Account.getCurUserId(new Service(null));check(Lab.changes==previous,"repeated confirmed guest does not repeatedly refresh");
   Account.getCurUser(new Service(new User("111","Name","name")));check(Account.identityKnown()&&"111".equals(Account.liveId()),"same stored user becomes confirmed live identity");
   Account.getCurUserId(new Service(null));check(Account.liveId()==null,"empty user ID confirms logout");
   Account.getCurUser(new Service(new User("111","Name","name")));check("111".equals(Account.liveId()),"rapid same-user sign-in is not hidden by profile throttling");
   return;
  }
  java.io.File old=new java.io.File(ctx.files,"tiktokmi/font");old.getParentFile().mkdirs();java.nio.file.Files.write(old.toPath(),new byte[]{1,2});
  Service a=new Service(new User("111","Lolipuzik1","lolipuzik1")),b=new Service(new User("222","Bob2","bob2"));
  Account.getCurUser(a);check(Account.identityKnown()&&"111".equals(Account.liveId()),"native profile confirms current identity");SharedPreferences one=AccountAppearance.prefs(ctx);
  check(one.getInt("accent",0)==123 && one.getBoolean("profile_gradient_on",false),"the one set starts from the old settings");
  check(Accent.colour()==123,"actual accent cache starts with them");
  check(!one.contains("profile_sync_token"),"verification secrets stay out of appearance storage");
  check(AccountAppearance.file(ctx,"font").isFile(),"font brought into the shared folder");
  Account.getCurUser(b);SharedPreferences two=AccountAppearance.prefs(ctx);
  check(two==one && two.getInt("accent",0)==123 && two.getBoolean("profile_gradient_on",false),"a second account has the same settings");
  check(AccountAppearance.file(ctx,"font").isFile(),"and the same font");
  check(Accent.colour()==123,"the accent does not change with the account");Accent.set(456);
  check("222".equals(Plugins.uid),"plugin account event");
  Account.getCurUser(a);check(AccountAppearance.prefs(ctx).getInt("accent",0)==456 && Accent.colour()==456,"what one account set, the other has");
  Account.rememberProfile(new com.ss.android.ugc.profile.platform.base.data.UserProfileInfo("111","Wrong1","lolipuzik1"));
  check("Lolipuzik1".equals(Account.canonicalName("111","Wrong1")),"secondary profile model cannot replace authoritative nickname");
  check("Other7".equals(Account.canonicalName("999","Other7")),"another profile unchanged");
  Account.getCurUser(new Service(null));check(Account.identityKnown()&&Account.liveId()==null&&"111".equals(Account.id()),"native null profile confirms logout while retaining stored identity");check(AccountAppearance.SHARED.equals(AccountAppearance.scope(ctx)) && AccountAppearance.prefs(ctx).getInt("accent",0)==456,"signed out, the settings are still there");
  Account.getCurUser(b);check(AccountAppearance.prefs(ctx).getInt("accent",0)==456 && Accent.colour()==456,"and after signing in again");
  // settings that were kept an account: the one set is a copy of the last account's
  Context kept=new Context();kept.files=new java.io.File(args[0],"kept");
  kept.getSharedPreferences("mod",0).edit().putString("account_id","222").putInt("accent",1).apply();
  kept.getSharedPreferences("tiktokmi_appearance_111",0).edit().putBoolean("_initialized",true).putInt("accent",5).apply();
  kept.getSharedPreferences("tiktokmi_appearance_222",0).edit().putBoolean("_initialized",true).putInt("accent",777).putString("font","mine").apply();
  java.io.File theirs=new java.io.File(kept.files,"tiktokmi/accounts/222/font");theirs.getParentFile().mkdirs();java.nio.file.Files.write(theirs.toPath(),new byte[]{7});
  Diary.said.clear();SharedPreferences shared=AccountAppearance.prefs(kept);
  check(shared.getInt("accent",0)==777 && "mine".equals(shared.getString("font","")),"the last account's settings become everybody's");
  check(new java.io.File(kept.files,"tiktokmi/accounts/shared/font").isFile() && theirs.isFile(),"its files are copied, and left where they were");
  check(kept.getSharedPreferences("tiktokmi_appearance_222",0).getInt("accent",0)==777,"and its own set is left as it was");
  check(Diary.said.size()==1,"said once: "+Diary.said);
  AccountAppearance.prefs(kept);check(Diary.said.size()==1,"and not brought over twice");
  Context out=new Context();out.files=new java.io.File(args[0],"out");
  out.getSharedPreferences("tiktokmi_appearance_guest",0).edit().putBoolean("_initialized",true).putInt("accent",31).apply();
  check(AccountAppearance.prefs(out).getInt("accent",0)==31,"nobody signed in: what the signed-out set had");
  check(!AccountAppearance.appearanceKey("account_id") && !AccountAppearance.appearanceKey("profile_preview_name"),"identity stays outside appearance");
  android.os.Handler.queued=true;Plugins.uid=null;
  AccountAppearance.select("111");AccountAppearance.select("222");AccountAppearance.select("111");
  android.os.Handler.jobs.get(0).run();check(Plugins.uid==null,"stale account callback must be ignored");
  android.os.Handler.jobs.get(1).run();check(Plugins.uid==null,"intermediate account callback must be ignored");
  android.os.Handler.jobs.get(2).run();check("111".equals(Plugins.uid),"only final account dispatches UI/plugin event");
  System.out.println("two-account migration, identity and appearance checks passed");
 }
}'''
class AppearanceRuntimeTest(unittest.TestCase):
 @unittest.skipUnless(shutil.which('javac') and shutil.which('java'),'JDK required')
 def test_two_accounts_and_logout(self):
  with tempfile.TemporaryDirectory() as directory:
   work=pathlib.Path(directory);sources=dict(STUBS)
   accent=(ROOT/'inject/java/mi/tiktokmi/Accent.java').read_text(encoding='utf-8')
   def method(signature):
    start=accent.index(signature);pos=accent.index('{',start);depth=1;end=pos+1
    while depth:
     if accent[end]=='{':depth+=1
     elif accent[end]=='}':depth-=1
     end+=1
    return accent[start:end]
   sources['mi/tiktokmi/Accent.java']='package mi.tiktokmi;import android.content.*;class Accent {static int cached;static final int BUILT_WITH=99;static final String KEY="accent",KEY_MATERIAL="accent_material";static int fromWallpaper(){return 0;}static void forget(){}static void refreshLikeViews(){}'+''.join(method(sig) for sig in ('static void reload()', 'public static int colour()', 'public static void set(', 'private static boolean follows(', 'private static SharedPreferences prefs()'))+'}'
   for name in ('Account','AccountAppearance'):
    sources['mi/tiktokmi/'+name+'.java']=(ROOT/('inject/java/mi/tiktokmi/'+name+'.java')).read_text(encoding='utf-8')
   sources['mi/tiktokmi/AppearanceHarness.java']=HARNESS
   __import__("android_doubles").with_mod(sources)
   for name,content in sources.items():
    target=work/name;target.parent.mkdir(parents=True,exist_ok=True);target.write_text(content,encoding='utf-8')
   built=subprocess.run(['javac','-source','8','-target','8','-encoding','UTF-8','-d',str(work)]+[str(work/name) for name in sources],capture_output=True,text=True)
   self.assertEqual(0,built.returncode,built.stderr)
   for phase in ([],['initial-logout'],['initial-logout-profile'],['restored-guest']):
    run=subprocess.run(['java','-cp',str(work),'mi.tiktokmi.AppearanceHarness',str(work/'files')]+phase,capture_output=True,text=True)
    self.assertEqual(0,run.returncode,run.stderr)
