"""Offline regression checks for paid-request configuration, isolation and diagnostics."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT

ROOT = pathlib.Path(__file__).resolve().parents[1]

PREFS = '''package android.content;import java.util.*;public class SharedPreferences{
 final Map<String,String> values=new HashMap<>();public boolean writable=true;
 public String getString(String k,String d){return values.containsKey(k)?values.get(k):d;}
 public Editor edit(){return new Editor();}public class Editor{final Map<String,String> next=new HashMap<>();public Editor putString(String k,String v){next.put(k,v);return this;}public boolean commit(){if(!writable)return false;values.putAll(next);return true;}}
}'''

HARNESS = r'''package mi.tiktokmi;
import java.io.*;import java.net.*;import java.util.*;import javax.net.ssl.*;import org.json.*;
public class Test {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static void reject(LabAiConfig.Snapshot s){try{LabAiConfig.validate(s);throw new AssertionError("accepted incompatible config");}catch(IllegalArgumentException expected){}}
 static int calls,mode;static JSONObject request;
 static class Connection extends HttpsURLConnection{
  final ByteArrayOutputStream out=new ByteArrayOutputStream();Connection(URL u){super(u);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  public String getCipherSuite(){return "test";}public java.security.cert.Certificate[] getLocalCertificates(){return null;}public java.security.cert.Certificate[] getServerCertificates(){return null;}
  public OutputStream getOutputStream(){return out;}
  public String getHeaderField(String name){return "x-request-id".equals(name)?"req_test-123":null;}
  public int getResponseCode()throws IOException{calls++;try{request=new JSONObject(out.toString("UTF-8"));}catch(Exception e){throw new IOException(e);}return mode==1?400:200;}
  public InputStream getErrorStream(){return new ByteArrayInputStream("{\"error\":{\"code\":\"unsupported_parameter\",\"param\":\"temperature\",\"message\":\"credential-test-key private source\"}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));}
  public InputStream getInputStream()throws IOException{try{
   if(mode==3)throw new IOException("credential-test-key in server error");
   if(mode==2)return new ByteArrayInputStream(new JSONObject().put("status","incomplete").put("incomplete_details",new JSONObject().put("reason","max_output_tokens")).toString().getBytes("UTF-8"));
   String answer=mode==4?"{\"cues\":[]}":request.optJSONObject("text")!=null&&request.getJSONObject("text").optJSONObject("format")!=null?"{\"cues\":[{\"id\":2,\"translation\":\"译文\"}]}":"answer";
   if(mode==5)return new ByteArrayInputStream(new JSONObject().put("status","completed").put("output",new JSONArray().put(new JSONObject().put("type","message").put("role","assistant").put("content",new JSONArray().put(new JSONObject().put("type","refusal").put("refusal","refused"))))).toString().getBytes("UTF-8"));
   JSONObject result=new JSONObject().put("status","completed").put("usage",new JSONObject().put("input_tokens",12).put("output_tokens",7).put("output_tokens_details",new JSONObject().put("reasoning_tokens",3)).put("secret","credential-test-key")).put("output",new JSONArray().put(new JSONObject().put("type","message").put("role","assistant").put("content",new JSONArray().put(new JSONObject().put("type","output_text").put("text",answer)))));
   return new ByteArrayInputStream(result.toString().getBytes("UTF-8"));
  }catch(IOException e){throw e;}catch(Exception e){throw new IOException(e);}}
 }
 static LabRecord record(){LabRecord r=new LabRecord();r.title="untrusted-title";r.cues.add(new LabCue(2,1000,3000,"private-source","旧译文"));return r;}
 public static void main(String[] args)throws Exception{
  android.content.Context c=new android.content.Context();
  LabAiConfig.Snapshot defaults=LabAiConfig.load(c);check(defaults.general.model.equals("legacy-model")&&defaults.general.maxOutputTokens==6000,"migration preserves model and budget");
  check(defaults.prompts.summary.contains("另起一段")&&defaults.prompts.visual.contains("段落之间空一行"),"default prompts request time paragraphs");
  LabAiConfig.Snapshot s=defaults.copy();s.general.reasoning="high";s.general.verbosity="low";s.general.maxOutputTokens=7000;s.prompts.instructions="Editable instructions";
  s.summary=s.general.copy();s.summary.model="summary-model";s.translation=s.general.copy();s.translation.model="translation-model";s.translation.verbosity="high";
  check(s.resolve("question").model.equals("summary-model"),"question inherits summary");check(s.resolve("translation").model.equals("translation-model"),"translation override");
  LabAiConfig.Options detached=s.resolve("question");detached.model="mutated";check(s.summary.model.equals("summary-model"),"resolved values are isolated");
  s.question=s.general.copy();s.question.model="question-model";s.question.reasoning="none";s.question.temperature=0.25;s.question.maxOutputTokens=0;
  check(LabAiConfig.save(c,s),"configuration commit");LabAiConfig.Snapshot restored=LabAiConfig.load(c);check(restored.json().toString().equals(s.json().toString())&&restored.fingerprint().equals(s.fingerprint()),"full JSON round trip and stable fingerprint");
  check(LabConfig.prefs(c).getString("model","").equals("legacy-model"),"legacy model updated atomically");
  check(LabAiConfig.savePreset(c,"style",s.prompts)&&LabAiConfig.presetNames(c).contains("style"),"preset persisted");check(LabAiConfig.loadPreset(c,"style").instructions.equals(s.prompts.instructions),"preset loaded");
  check(LabAiConfig.deletePreset(c,"style")&&LabAiConfig.presetNames(c).isEmpty(),"preset deletion");
  LabConfig.prefs(c).writable=false;check(!LabAiConfig.save(c,s)&&!LabAiConfig.savePreset(c,"unsaved",s.prompts),"failed commits reported");LabConfig.prefs(c).writable=true;
  LabAiConfig.Snapshot invalid=LabAiConfig.defaults("gpt-6.1-sol");invalid.general.reasoning="none";reject(invalid);
  invalid=LabAiConfig.defaults("gpt-6-luna");invalid.general.temperature=0.2;reject(invalid);invalid.general.reasoning="none";LabAiConfig.validate(invalid);invalid.general.topP=0.9;reject(invalid);
  invalid=LabAiConfig.defaults("gpt-6-luna");invalid.general.reasoning="minimal";reject(invalid);invalid.general.reasoning="max";LabAiConfig.validate(invalid);
  invalid=defaults.copy();invalid.general.temperature=Double.NaN;reject(invalid);invalid=defaults.copy();invalid.general.maxOutputTokens=-1;reject(invalid);
  JSONObject preview=LabOpenAi.preview(defaults,record(),null,true);check(calls==0&&!preview.toString().contains("base64")&&preview.toString().contains("离线预览"),"preview does not connect and uses frame placeholders");
  check(preview.getString("model").equals("legacy-model")&&preview.optInt("max_output_tokens",0)==6000&&!preview.has("reasoning")&&!preview.has("text")&&!preview.has("temperature")&&!preview.has("top_p"),"default request parameters unchanged");
  URL.setURLStreamHandlerFactory(protocol->protocol.equals("https")?new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Connection(u);}}:null);
  LabOpenAi client=new LabOpenAi("credential-test-key",s,new LabJobs.Control());String captured=s.fingerprint();s.general.model="later";s.prompts.instructions="later instructions";
  check(client.analyze(record(),null,null).equals("answer"),"summary succeeds");check(request.getString("model").equals("summary-model")&&request.getString("instructions").contains("Editable instructions"),"client captures configuration");
  check(request.getJSONObject("reasoning").getString("effort").equals("high")&&request.getJSONObject("text").getString("verbosity").equals("low")&&request.optInt("max_output_tokens",0)==7000,"effective request parameters sent");
  JSONObject report=client.lastReport();check(report.getString("configFingerprint").equals(captured)&&report.getString("requestId").equals("req_test-123")&&report.getString("purpose").equals("summary")&&report.optLong("elapsedMs",-1)>=0&&report.getJSONObject("usage").optInt("output_tokens",0)==7,"successful diagnostics");check(report.optInt("subtitleCount",0)==1&&report.optInt("imageCount",-1)==0&&report.optInt("inputMessageCount",0)==2,"bounded evidence overview");
  check(!report.toString().contains("credential-test-key")&&!report.toString().contains("private-source")&&!report.has("input"),"diagnostics omit credentials, evidence and unknown usage fields");report.put("status","changed");check(client.lastReport().getString("status").equals("completed"),"report copies isolated");
  client.translate(record().cues);check(request.getString("model").equals("translation-model")&&request.getJSONObject("text").getString("verbosity").equals("high")&&request.getJSONObject("text").getJSONObject("format").optBoolean("strict",false),"translation merges verbosity with strict schema");
  client.analyze(record(),"real question",null);check(request.getString("model").equals("question-model")&&!request.has("max_output_tokens")&&request.get("temperature") instanceof Number&&request.toString().contains("real question")&&request.getString("instructions").contains("围绕用户的问题"),"question overrides and original user message preserved");
  mode=4;try{client.translate(record().cues);throw new AssertionError("accepted invalid translation");}catch(LabJobs.Failure expected){}check(client.lastReport().getString("status").equals("failed")&&client.lastReport().getString("errorCode").equals("invalid_translation"),"rejected translation is recorded as a semantic failure");
  mode=5;try{client.analyze(record(),null,null);throw new AssertionError("accepted refusal");}catch(LabJobs.Failure expected){}check(client.lastReport().getString("status").equals("failed"),"refusal is a semantic failure rather than a network error");
  mode=1;int before=calls;try{client.analyze(record(),null,null);throw new AssertionError("accepted HTTP error");}catch(LabJobs.Failure expected){check(expected.getMessage().contains("不兼容"),"parameter error guidance");}
  report=client.lastReport();check(calls==before+1&&report.getString("errorCode").equals("unsupported_parameter")&&report.getString("errorParam").equals("temperature")&&!report.toString().contains("credential-test-key"),"one attempt and sanitized errors");
  mode=2;try{client.analyze(record(),null,null);throw new AssertionError("accepted exhausted budget");}catch(LabJobs.Failure expected){check(expected.getMessage().contains("预算已耗尽"),"budget guidance");}check(client.lastReport().getString("incompleteReason").equals("max_output_tokens"),"incomplete diagnostics");
  mode=3;try{client.analyze(record(),null,null);throw new AssertionError("accepted network failure");}catch(IOException expected){}check(client.lastReport().getString("status").equals("network_error")&&!client.lastReport().toString().contains("credential-test-key"),"network failures retain safe diagnostics");
 }
}'''


class LabAiRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_configuration_requests_and_diagnostics(self):
        json_object = JSON_OBJECT.replace("public JSONObject(){}", '''public Object get(String k){return data.get(k);}public Object opt(String k){return data.get(k);}public boolean has(String k){return data.containsKey(k);}public Iterator<String> keys(){return data.keySet().iterator();}public int length(){return data.size();}public Object remove(String k){return data.remove(k);}public JSONObject optJSONObject(String k){Object v=data.get(k);return v instanceof JSONObject?(JSONObject)v:null;}public JSONObject getJSONObject(String k){return (JSONObject)data.get(k);}public JSONArray getJSONArray(String k){return (JSONArray)data.get(k);}public String optString(String k){return optString(k,"");}public JSONObject(){}''').replace('return Long.valueOf(token);', 'if(token.indexOf(\'.\')>=0||token.indexOf(\'e\')>=0||token.indexOf(\'E\')>=0)return Double.valueOf(token);return Long.valueOf(token);')
        json_array = JSON_ARRAY.replace("final List<Object>", "public Object get(int i){return data.get(i);}public JSONObject getJSONObject(int i){return (JSONObject)data.get(i);}final List<Object>")
        sources = {
            "org/json/JSONObject.java": json_object,
            "org/json/JSONArray.java": json_array,
            "android/content/SharedPreferences.java": PREFS,
            "android/content/Context.java": "package android.content;public class Context{public final SharedPreferences prefs=new SharedPreferences();}",
            "mi/tiktokmi/LabConfig.java": "package mi.tiktokmi;class LabConfig{static android.content.SharedPreferences prefs(android.content.Context c){return c.prefs;}static String model(android.content.Context c){return c.prefs.getString(\"model\",\"legacy-model\");}}",
            "mi/tiktokmi/LabJobs.java": "package mi.tiktokmi;class LabJobs{static class Failure extends java.io.IOException{Failure(String s){super(s);}}static class Control{boolean cancelled;void check()throws Failure{}void attach(java.net.HttpURLConnection c){}void detach(java.net.HttpURLConnection c){}}}",
            "mi/tiktokmi/LabRecord.java": "package mi.tiktokmi;import java.util.*;class LabRecord{String title=\"\",timing=\"segments\",summary=\"\",visualSummary=\"\";List<LabCue> cues=new ArrayList<>(),sentenceCues=new ArrayList<>();List<Message> messages=new ArrayList<>();static class Message{String role,text;}LabRecord copy(){return this;}}",
            "mi/tiktokmi/LabSubtitleReading.java": "package mi.tiktokmi;class LabSubtitleReading{static boolean savedValid(LabRecord r){return false;}}",
            "mi/tiktokmi/Test.java": HARNESS,
        }
        for name in ("LabAiConfig", "LabOpenAi", "LabModels", "LabCue"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                path = work / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(source, encoding="utf-8")
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            run = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test"], capture_output=True, text=True, timeout=30)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)


if __name__ == "__main__":
    unittest.main()
