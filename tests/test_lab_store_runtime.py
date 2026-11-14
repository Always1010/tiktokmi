"""Exercise personal-library persistence, isolation and cache deletion boundaries."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

ROOT = pathlib.Path(__file__).resolve().parents[1]

# A deliberately small JSON double with actual disk serialization and parsing.
JSON_OBJECT = r'''package org.json;import java.util.*;
public class JSONObject {
 final Map<String,Object> data=new LinkedHashMap<>();
 public JSONObject(){}
 public JSONObject(String raw){Object parsed=new Parser(raw).read();if(!(parsed instanceof JSONObject))throw new IllegalArgumentException();data.putAll(((JSONObject)parsed).data);}
 public JSONObject put(String k,Object v){data.put(k,v);return this;}
 public String getString(String k){Object v=data.get(k);if(!(v instanceof String))throw new IllegalArgumentException();return (String)v;}
 public String optString(String k,String d){Object v=data.get(k);return v instanceof String?(String)v:d;}
 public int optInt(String k,int d){Object v=data.get(k);return v instanceof Number?((Number)v).intValue():d;}
 public long optLong(String k,long d){Object v=data.get(k);return v instanceof Number?((Number)v).longValue():d;}
 public boolean optBoolean(String k,boolean d){Object v=data.get(k);return v instanceof Boolean?(Boolean)v:d;}
 public JSONArray optJSONArray(String k){Object v=data.get(k);return v instanceof JSONArray?(JSONArray)v:null;}
 public String toString(){StringJoiner j=new StringJoiner(",","{","}");for(Map.Entry<String,Object> e:data.entrySet())j.add(encode(e.getKey())+":"+encode(e.getValue()));return j.toString();}
 static String encode(Object v){if(v==null)return "null";if(!(v instanceof String))return v.toString();StringBuilder b=new StringBuilder("\"");for(char c:((String)v).toCharArray()){switch(c){case '"':b.append("\\\"");break;case '\\':b.append("\\\\");break;case '\n':b.append("\\n");break;case '\r':b.append("\\r");break;case '\t':b.append("\\t");break;default:if(c<32)b.append(String.format("\\u%04x",(int)c));else b.append(c);}}return b.append('"').toString();}
 static class Parser{
  final String s;int p;Parser(String s){this.s=s;}
  void ws(){while(p<s.length()&&Character.isWhitespace(s.charAt(p)))p++;}
  char next(){if(p>=s.length())throw new IllegalArgumentException();return s.charAt(p++);}
  void expect(char c){ws();if(next()!=c)throw new IllegalArgumentException();}
  Object read(){Object v=value();ws();if(p!=s.length())throw new IllegalArgumentException();return v;}
  String string(){expect('"');StringBuilder b=new StringBuilder();for(;;){char c=next();if(c=='"')return b.toString();if(c=='\\'){c=next();switch(c){case 'n':c='\n';break;case 'r':c='\r';break;case 't':c='\t';break;case 'u':c=(char)Integer.parseInt(s.substring(p,p+4),16);p+=4;break;}}b.append(c);}}
  Object value(){ws();char c=s.charAt(p);if(c=='"')return string();if(c=='{'){p++;JSONObject o=new JSONObject();ws();if(s.charAt(p)=='}'){p++;return o;}for(;;){String k=string();expect(':');o.put(k,value());ws();c=next();if(c=='}')return o;if(c!=',')throw new IllegalArgumentException();}}if(c=='['){p++;JSONArray a=new JSONArray();ws();if(s.charAt(p)==']'){p++;return a;}for(;;){a.put(value());ws();c=next();if(c==']')return a;if(c!=',')throw new IllegalArgumentException();}}int start=p;while(p<s.length()&&",]} \n\r\t".indexOf(s.charAt(p))<0)p++;String token=s.substring(start,p);if(token.equals("true"))return true;if(token.equals("false"))return false;if(token.equals("null"))return null;return Long.valueOf(token);}
 }
}'''
JSON_ARRAY = r'''package org.json;import java.util.*;public class JSONArray{
 final List<Object> data=new ArrayList<>();public JSONArray put(Object v){data.add(v);return this;}
 public int length(){return data.size();}public Object opt(int i){return i>=0&&i<data.size()?data.get(i):null;}
 public JSONObject optJSONObject(int i){Object v=opt(i);return v instanceof JSONObject?(JSONObject)v:null;}
 public String toString(){StringJoiner j=new StringJoiner(",","[","]");for(Object v:data)j.add(JSONObject.encode(v));return j.toString();}
}'''

HARNESS = r'''package mi.tiktokmi;import java.io.*;import java.nio.file.*;import java.util.*;
public class Test {
 static void check(boolean v,String what){if(!v)throw new AssertionError(what);}
 static void history(android.content.Context c)throws Exception{
  check(LabStore.history(c,"history").isEmpty(),"new account has no generated history");
  LabStore.remember(c,snapshot("history","metadata"));
  LabStore.update(c,"history","partial",r->{r.cues.add(new LabCue(0,0,100,"partial",""));r.error="interrupted";});
  check(LabStore.history(c,"history").isEmpty(),"metadata, failed tasks and incomplete checkpoints are excluded");
  for(int i=0;i<502;i++){final int n=i;LabStore.update(c,"history","v"+i,r->{r.summary="summary "+n;r.favorite=n==0;});}
  List<LabRecord> entries=LabStore.history(c,"history");
  check(entries.size()==500&&entries.get(0).id.equals("v501")&&entries.get(499).id.equals("v2"),"history keeps the latest 500 in generation order");
  LabStore.update(c,"history","v2",r->{r.favorite=true;r.tags.add("tag");r.error="failed retry";});
  check(LabStore.history(c,"history").get(0).id.equals("v501"),"metadata and errors do not reorder results");
  LabStore.update(c,"history","v0",r->r.title="changed title");
  check(LabStore.history(c,"history").size()==500&&LabStore.history(c,"history").get(0).id.equals("v501"),"evicted entries do not return on metadata edits");
  check(LabStore.get(c,"history","v0").favorite&&LabStore.get(c,"history","v1").summary.equals("summary 1"),"retention preserves saved library content and favorites");
  LabStore.update(c,"history","v0",r->r.saveSummary(false,"summary 0","new request"));
  check(LabStore.history(c,"history").get(0).id.equals("v0")&&LabStore.history(c,"history").size()==500,"successful regeneration reenters history without duplicates");
  LabStore.update(c,"history","partial",r->r.transcriptionComplete=true);
  check(LabStore.history(c,"history").get(0).id.equals("partial"),"completed original subtitles are retained even if translation is unfinished");
  LabStore.update(c,"history","partial",r->{r.cues.get(0).translation="translated";r.saveSummary(true,"visual result","request");});
  entries=LabStore.history(c,"history");int matches=0;for(LabRecord r:entries)if(r.id.equals("partial"))matches++;
  check(matches==1&&entries.size()==500&&entries.get(0).visualSummary.equals("visual result"),"subtitles and both summaries share one video history entry");
  check(LabStore.history(c,"another-history").isEmpty(),"history is account isolated");
  LabStore.delete(c,"history","v501");
  check(LabStore.history(c,"history").size()==499,"deleting a library record removes its history reference");
  LabStore.update(c,"history","replacement",r->r.summary="replacement");
  LabRecord old=snapshot("migration","old-result");old.summary="legacy summary";old.updatedAt=7;
  write(new File(LabStore.directory(c,"migration",old.id),"record.json"),old.json().toString());
  check(LabStore.history(c,"migration").size()==1,"existing generated results are backfilled on first access");
 }
 static void write(File f,String s)throws Exception{f.getParentFile().mkdirs();Files.writeString(f.toPath(),s);}
 static LabRecord snapshot(String scope,String id){LabRecord r=new LabRecord();r.scope=scope;r.id=id;r.title="A \"title\"\n中文";r.sources.add("https://example.test/one");return r;}
 public static void main(String[] args)throws Exception{
  android.content.Context c=new android.content.Context(new File(args[0]));
  if(args.length>1){check(LabStore.history(c,"history").size()==500&&LabStore.history(c,"history").get(0).id.equals("replacement"),"bounded history survives a fresh process");LabRecord r=LabStore.get(c,"one","a");check(r!=null&&r.summary.equals("saved summary")&&r.favorite&&r.tags.size()==1&&r.bilingualComplete()&&r.asrModel.equals("whisper-1")&&r.summaryGeneration.equals("summary config")&&r.visualGeneration.equals("visual config"),"fresh process reads the complete record and its original transcription model");return;}
  history(c);
  LabRecord legacy=LabRecord.from(new org.json.JSONObject("{\"version\":1,\"scope\":\"legacy\",\"id\":\"old\"}"));check(legacy.asrModel.isEmpty()&&legacy.summaryGeneration.isEmpty()&&legacy.visualGeneration.isEmpty()&&legacy.lastGeneration.isEmpty(),"older library records keep an unspecified transcription model");
  LabRecord source=snapshot("one","a");source.summary="untrusted snapshot";LabRecord initial=LabStore.remember(c,source);
  check(initial.summary.isEmpty()&&!initial.favorite,"remember accepts only source metadata");
  source.sources.clear();check(LabStore.get(c,"one","a").sources.size()==1,"snapshot is detached");
  LabRecord generated=LabStore.update(c,"one","a",r->{r.favorite=true;r.tags.add("saved");r.summary="saved summary";r.visualSummary="visual";r.summaryGeneration="summary config";r.visualGeneration="visual config";r.lastGeneration="last config";r.transcript="hello\nworld";r.mediaHash="hash";r.asrModel="whisper-1";r.transcriptionComplete=true;r.cues.add(new LabCue(7,10,100,"hello","你好"));r.messages.add(new LabRecord.Message("user","question"));});
  long created=generated.createdAt;
  check(LabStore.get(c,"one","a").summaryGeneration.equals("summary config")&&LabStore.get(c,"one","a").visualGeneration.equals("visual config")&&LabStore.get(c,"one","a").lastGeneration.equals("last config"),"generation records are persisted with their matching results");
  generated.cues.get(0).translation="mutated";generated.messages.get(0).text="mutated";generated.tags.clear();
  LabRecord fresh=LabStore.get(c,"one","a");check(fresh.bilingualComplete()&&fresh.cues.get(0).translation.equals("你好")&&fresh.messages.get(0).text.equals("question")&&fresh.tags.size()==1,"nested reads are detached");
  LabRecord refreshed=snapshot("one","a");refreshed.title="new title";refreshed.sources.set(0,"https://example.test/refreshed");LabRecord merged=LabStore.remember(c,refreshed);
  check(merged.summary.equals("saved summary")&&merged.visualSummary.equals("visual")&&merged.favorite&&merged.tags.size()==1&&merged.cues.size()==1&&merged.createdAt==created&&merged.sources.get(0).endsWith("refreshed")&&merged.asrModel.equals("whisper-1")&&merged.summaryGeneration.equals("summary config")&&merged.visualGeneration.equals("visual config"),"refresh preserves generated data and original transcription model");
  for(String entry:new String[]{"feed","favorites","likes","profile"}){
   LabRecord visit=snapshot("one","a");visit.title=entry;visit.shareUrl="https://example.test/video/a?entry="+entry;visit.sources.set(0,"https://example.test/"+entry);
   LabRecord reused=LabStore.remember(c,visit);
   check(reused.bilingualComplete()&&reused.summary.equals("saved summary")&&reused.visualSummary.equals("visual")&&reused.messages.size()==1&&LabStore.list(c,"one").size()==1,"entry metadata cannot duplicate or replace the video's generated results");
  }
  LabStore.remember(c,snapshot("two","a"));check(!LabStore.get(c,"two","a").favorite&&LabStore.list(c,"one").size()==1,"accounts isolated");
  File damaged=LabStore.directory(c,"one","damaged");write(new File(damaged,"record.json"),"{invalid");check(LabStore.list(c,"one").size()==1&&LabStore.get(c,"one","damaged")==null,"malformed files skipped");
  File old=LabStore.directory(c,"one","a");write(new File(old,"record.json.tmp"),"partial");check(LabStore.get(c,"one","a").summary.equals("saved summary"),"interrupted write preserves prior record");
  try{LabStore.update(c,"one","a",r->{r.summary="broken";throw new IllegalStateException();});throw new AssertionError();}catch(IllegalStateException expected){}
  check(LabStore.get(c,"one","a").summary.equals("saved summary"),"editor failure preserves prior record");
  check(!LabStore.offline(c,fresh),"no implicit video save");write(LabStore.video(c,fresh),"video");write(new File(LabStore.work(c,fresh),"audio.wav"),"cache");
  long bytes=LabStore.bytes(c,"one");LabStore.clearWork(c);check(LabStore.offline(c,fresh)&&LabStore.get(c,"one","a").bilingualComplete()&&LabStore.bytes(c,"one")==bytes,"clear cache preserves saved video and records");
  LabStore.removeVideo(c,fresh);check(!LabStore.offline(c,fresh)&&LabStore.get(c,"one","a").summary.equals("saved summary"),"remove video preserves record");
  LabRecord odd=snapshot("../scope","../../id");File oddDir=LabStore.directory(c,odd.scope,odd.id);check(oddDir.toPath().startsWith(c.getFilesDir().toPath()),"identities are hashed");
  LabStore.remember(c,odd);File external=new File(c.getFilesDir(),"outside");write(new File(external,"keep"),"outside");Files.createSymbolicLink(new File(oddDir,"escape").toPath(),external.toPath());LabStore.delete(c,odd.scope,odd.id);check(new File(external,"keep").isFile(),"delete does not follow symlinks");
  File otherVideo=LabStore.video(c,LabStore.get(c,"two","a"));write(otherVideo,"other video");LabStore.delete(c,"two","a");check(LabStore.get(c,"two","a")==null&&LabStore.get(c,"one","a")!=null,"delete is scoped");
  LabRecord count=snapshot("one","count");LabStore.remember(c,count);List<Thread> threads=new ArrayList<>();for(int i=0;i<4;i++){Thread t=new Thread(()->{for(int n=0;n<20;n++)LabStore.update(c,"one","count",r->r.durationMs++);});threads.add(t);t.start();}for(Thread t:threads)t.join();check(LabStore.get(c,"one","count").durationMs==80,"updates load latest under lock");
  org.json.JSONObject oldJson=new org.json.JSONObject().put("version",1).put("scope","legacy").put("id","history").put("summary","old summary").put("visualSummary","old visual").put("summaryGeneration","same report").put("visualGeneration","same report").put("lastGeneration","same report").put("updatedAt",123L);
  LabRecord history=LabRecord.from(oldJson);check(history.summaries.size()==2&&history.generations.size()==1&&history.summaries.get(0).at==123,"legacy results and diagnostics migrate once with duplicate pointers coalesced");
  history=LabRecord.from(history.json());check(history.summaries.size()==2&&history.generations.size()==1,"repeated reads do not duplicate migrated history");
  history.saveSummary(false,"new summary","new report");history.addGeneration("new report");LabRecord historyCopy=history.copy();historyCopy.summaries.get(0).text="changed";historyCopy.generations.get(0).report="changed";check(history.summaries.get(0).text.equals("old summary")&&history.generations.get(0).report.equals("same report"),"history copies are detached");
  LabStore.remember(c,snapshot("one","large"));char[] content=new char[16*1024*1024+1];Arrays.fill(content,'x');String largeText=new String(content);
  LabStore.update(c,"one","large",r->r.summary=largeText);LabRecord large=LabStore.get(c,"one","large");check(large!=null&&large.summary.equals(largeText)&&new File(LabStore.directory(c,"one","large"),"record.json").length()>16L*1024*1024,"records larger than 16 MiB survive atomic saving and loading");LabStore.delete(c,"one","large");
  byte[] cover=new byte[2*1024*1024+1];cover[cover.length-1]=42;check(LabStore.coverFile(c,fresh)==null&&LabStore.saveCover(c,fresh,cover)&&LabStore.hasCover(c,fresh)&&LabStore.coverFile(c,fresh).length()==cover.length&&Arrays.equals(LabStore.cover(c,fresh),cover),"cover persistence and legacy bytes API have no 2 MiB quota");
  long coverTicket=LabStore.coverRevision();LabRecord recreated=snapshot("one","recreated-cover");LabStore.remember(c,recreated);LabStore.delete(c,recreated.scope,recreated.id);LabStore.remember(c,recreated);check(LabStore.coverRevision()!=coverTicket&&!LabStore.saveCover(c,recreated,cover,coverTicket)&&LabStore.coverFile(c,recreated)==null,"deletion invalidates delayed cover writers even when the same record is recreated");LabStore.delete(c,recreated.scope,recreated.id);
  LabRecord empty=snapshot("one","no-record");check(LabStore.coverFile(c,empty)==null&&!LabStore.saveCover(c,empty,cover),"cover writes cannot recreate deleted records");
  File coverPath=LabStore.coverFile(c,fresh);check(coverPath.delete(),"remove cover fixture");File externalCover=new File(c.getFilesDir(),"external-cover");write(externalCover,"private");Files.createSymbolicLink(coverPath.toPath(),externalCover.toPath());check(LabStore.coverFile(c,fresh)==null&&!LabStore.hasCover(c,fresh)&&!LabStore.saveCover(c,fresh,cover),"cover lookup and writing reject symlink escapes");Files.delete(coverPath.toPath());
  check(LabCue.index(fresh.cues,10)==0&&LabCue.index(fresh.cues,99)==0&&LabCue.index(fresh.cues,100)==-1&&LabCue.index(fresh.cues,0)==-1,"half-open cue ranges");
 }
}'''


class LabStoreRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_settings_defaults_and_secure_storage_fails_closed(self):
        sources = {
            "android/content/Context.java": '''package android.content;import java.io.File;public class Context{public static final int MODE_PRIVATE=0;final File root;final SharedPreferences preferences=new SharedPreferences();public Context(File root){this.root=root;}public File getNoBackupFilesDir(){return new File(root,"no-backup");}public SharedPreferences getSharedPreferences(String n,int m){if(!n.equals("mi_lab"))throw new AssertionError();return preferences;}}''',
            "android/content/SharedPreferences.java": '''package android.content;import java.util.*;public class SharedPreferences{final Map<String,Object> map=new HashMap<>();public boolean getBoolean(String k,boolean d){return map.containsKey(k)?(Boolean)map.get(k):d;}public String getString(String k,String d){return (String)map.getOrDefault(k,d);}public Editor edit(){return new Editor();}public class Editor{public Editor putBoolean(String k,boolean v){map.put(k,v);return this;}public Editor putString(String k,String v){map.put(k,v);return this;}public void apply(){}}}''',
            "android/security/keystore/KeyProperties.java": '''package android.security.keystore;public class KeyProperties{public static final String KEY_ALGORITHM_AES="AES",BLOCK_MODE_GCM="GCM",ENCRYPTION_PADDING_NONE="NoPadding";public static final int PURPOSE_ENCRYPT=1,PURPOSE_DECRYPT=2;}''',
            "android/security/keystore/KeyGenParameterSpec.java": '''package android.security.keystore;public class KeyGenParameterSpec implements java.security.spec.AlgorithmParameterSpec{public static class Builder{public Builder(String s,int p){}public Builder setBlockModes(String... v){return this;}public Builder setEncryptionPaddings(String... v){return this;}public Builder setRandomizedEncryptionRequired(boolean b){return this;}public KeyGenParameterSpec build(){return new KeyGenParameterSpec();}}}''',
            "mi/tiktokmi/LabConfig.java": (ROOT / "inject/java/mi/tiktokmi/LabConfig.java").read_text(),
            "mi/tiktokmi/LabModels.java": (ROOT / "inject/java/mi/tiktokmi/LabModels.java").read_text(),
            "mi/tiktokmi/Test.java": r'''package mi.tiktokmi;import java.io.*;import java.nio.file.*;public class Test{
 static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
 public static void main(String[] args)throws Exception{
  android.content.Context c=new android.content.Context(new File(args[0]));
  check(LabConfig.enabled(c)&&LabConfig.autoCaptions(c)&&LabConfig.model(c).equals("gpt-6-luna")&&LabConfig.key(c).isEmpty(),"first run enables the laboratory with the default answer model and no key");
  LabConfig.setEnabled(c,false);check(!LabConfig.enabled(c)&&!LabConfig.autoCaptions(c),"an explicit disabled preference overrides the enabled default");
  LabConfig.setEnabled(c,true);check(LabConfig.enabled(c)&&LabConfig.autoCaptions(c),"the laboratory can be enabled again");
  LabConfig.prefs(c).edit().putBoolean("auto_captions",false).apply();check(!LabConfig.autoCaptions(c),"automatic caption preference applies");
  LabConfig.setModel(c," chosen-model ");check(LabConfig.model(c).equals("chosen-model"),"model is configurable");
  LabConfig.setModel(c,"ft:gpt-6-luna:org:custom");check(LabConfig.model(c).equals("ft:gpt-6-luna:org:custom"),"existing custom model IDs remain selected");
  LabConfig.setModel(c,"  ");check(LabConfig.model(c).equals(LabModels.DEFAULT_MODEL),"blank legacy settings use the default answer model");
  LabConfig.prefs(c).edit().putBoolean("model",true).apply();check(LabConfig.model(c).equals(LabModels.DEFAULT_MODEL),"corrupt preference types recover to the default without crashing");
  LabConfig.setModel(c,null);check(LabConfig.model(c).equals(LabModels.DEFAULT_MODEL),"null settings use the default answer model");
  check(LabModels.count()==3&&LabModels.indexOf(LabModels.DEFAULT_MODEL)==0&&LabModels.id(1).equals("gpt-6.1-terra")&&LabModels.id(2).equals("gpt-6.1-sol"),"offline presets match their selectable IDs");
  check(LabModels.validModelId("gpt-6.1-sol")&&LabModels.validModelId("ft:gpt-6-luna:org:custom")&&!LabModels.validModelId("model with spaces")&&!LabModels.validModelId("provider/model")&&!LabModels.validModelId("   ")&&!LabModels.validModelId(null),"preset and custom IDs match the Responses client's accepted format");
  String maxModel=new String(new char[128]).replace((char)0,'a');check(LabModels.validModelId(maxModel)&&!LabModels.validModelId(maxModel+"a"),"custom model length follows the Responses client's limit");
  check(LabConfig.transcriber(c).equals("whisper-1"),"Whisper is the default transcriber");LabConfig.setTranscriber(c,"gpt-transcribe");check(LabConfig.transcriber(c).equals("gpt-transcribe"),"experimental transcriber is selectable");
  LabConfig.prefs(c).edit().putString("transcriber","unsupported").apply();check(LabConfig.transcriber(c).equals("whisper-1"),"invalid saved model falls back to Whisper");
  LabConfig.prefs(c).edit().putBoolean("transcriber",true).apply();check(LabConfig.transcriber(c).equals("whisper-1"),"invalid saved preference type falls back to Whisper");
  LabConfig.setTranscriber(c,"whisper-1");check(LabConfig.transcriber(c).equals("whisper-1"),"Whisper remains explicitly selectable");
  try{LabConfig.setTranscriber(c,"unsupported");throw new AssertionError();}catch(IllegalArgumentException expected){}
  String secret="private-api-key";
  try{LabConfig.saveKey(c,secret);throw new AssertionError("host must not have AndroidKeyStore");}catch(Exception expected){check(!expected.toString().contains(secret),"sanitized secure storage error");}
  check(LabConfig.key(c).isEmpty(),"failed key save creates no fallback");
  File envelope=new File(c.getNoBackupFilesDir(),"mi_lab/key.enc");envelope.getParentFile().mkdirs();Files.writeString(envelope.toPath(),"bad encrypted blob");
  try{LabConfig.key(c);throw new AssertionError("corrupted encrypted key must fail");}catch(IllegalStateException expected){check(!expected.toString().contains(secret),"sanitized read error");}
  LabConfig.saveKey(c,"");check(LabConfig.key(c).isEmpty(),"explicit empty key removes encrypted blob");
 }
}''',
        }
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            run = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", str(work / "app")], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            self.assertFalse(any(path.is_file() for path in (work / "app").rglob("*")))

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_persistence_merges_account_isolation_and_deletion(self):
        sources = {
            "org/json/JSONObject.java": JSON_OBJECT,
            "org/json/JSONArray.java": JSON_ARRAY,
            "android/content/Context.java": '''package android.content;import java.io.File;public class Context{final File root;public Context(File root){this.root=root;}public File getFilesDir(){return new File(root,"files");}public File getCacheDir(){return new File(root,"cache");}}''',
            "mi/tiktokmi/Test.java": HARNESS,
        }
        for name in ("LabCue", "LabRecord", "LabStore"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, text in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(text, encoding="utf-8")
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            for phase in ([], ["restart"]):
                run = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", str(work / "app")] + phase, capture_output=True, text=True, timeout=30)
                self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            import json
            saved = list((work / "app/files/mi_lab").glob("*/*/record.json"))
            self.assertTrue(any(json.loads(path.read_text()).get("summary") == "saved summary" for path in saved if path.parent.name != "damaged" and path.read_text() != "{invalid"))


if __name__ == "__main__":
    unittest.main()
