from network_doubles import with_network
"""Shared subtitle checkpoints must gate every paid summary and question request."""
import pathlib
import shutil
import subprocess
import tempfile
import unittest

from test_lab_store_runtime import JSON_ARRAY, JSON_OBJECT

ROOT = pathlib.Path(__file__).resolve().parents[1]

HARNESS = r'''package mi.tiktokmi;
import java.io.*;import java.net.*;import java.util.*;import javax.net.ssl.*;import org.json.*;
public class Test {
 static int speech,whisper,speechChunks,translation,analysis;static boolean failSpeech=true,failWhisper,failTranslation=true,failAnalysis=true,badWhisper,expectImages;static String activeId="video",requestedModel="",requestedReasoning="",requestedVerbosity="",requestedQuestion="",expectedCredential="test-key",requestedAuthorization="";static int requestedBudget;static boolean sentenceMode,failSentenceSecond,cancelSentence,changeSentenceSource;static int sentenceCalls;static int longWhisperCalls,failLongPart;static boolean silentPart,allSilent;
 static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
 static void done(LabRecord r)throws Exception{long until=System.nanoTime()+5_000_000_000L;while(LabJobs.busy(r)){if(System.nanoTime()>until)throw new AssertionError("job timeout");Thread.sleep(5);}}
 static void reject(JSONObject response)throws Exception{try{LabOpenAi.outputText(response);throw new AssertionError("accepted non-completion");}catch(LabJobs.Failure expected){}}
 static JSONObject output(String text)throws Exception{return new JSONObject().put("status","completed").put("output_text","wrong convenience field").put("output",new JSONArray().put(new JSONObject().put("type","reasoning")).put(new JSONObject().put("type","message").put("role","assistant").put("content",new JSONArray().put(new JSONObject().put("type","output_text").put("text",text)))));}
 static class Connection extends HttpsURLConnection {
  final ByteArrayOutputStream posted=new ByteArrayOutputStream();int code;String result;
  Connection(URL u){super(u);}
  volatile boolean disconnected;public void connect(){}public void disconnect(){disconnected=true;}public boolean usingProxy(){return false;}
  public String getCipherSuite(){return "test";}public java.security.cert.Certificate[] getLocalCertificates(){return null;}public java.security.cert.Certificate[] getServerCertificates(){return null;}
  public OutputStream getOutputStream(){return posted;}
  public int getContentLength(){return url.getHost().equals("cdn.example")?1:-1;}
  public long getContentLengthLong(){throw new NoSuchMethodError("Android 6 has no getContentLengthLong");}
  public String getContentType(){return url.getHost().equals("cdn.example")?"video/mp4":"application/json";}
  public int getResponseCode()throws IOException{if(result!=null)return code;try{
   if(url.getHost().equals("cdn.example")){check(getRequestProperty("Authorization")==null,"CDN must not receive API credentials");return 200;}
   check(url.getHost().equals("api.openai.com"),"only official API receives credentials");requestedAuthorization=getRequestProperty("Authorization");check(requestedAuthorization.equals("Bearer "+expectedCredential),"API authorization captures the chosen credential");
   if(url.getPath().endsWith("transcriptions")){
    speech++;String body=posted.toString("UTF-8");boolean timed=body.contains("whisper-1");
    LabRecord started=LabStore.get(context,"account",activeId);check(started.asrModel.equals(timed?"whisper-1":"gpt-transcribe"),"engine persisted before request");
    check(!body.contains("name=\"language\""),"source language is automatic");
    if(timed){
     whisper++;check(body.contains("verbose_json")&&body.contains("name=\"timestamp_granularities[]\"")&&body.contains("segment"),"Whisper segment request fields");
     if(LabAudio.longAudio){longWhisperCalls++;if(longWhisperCalls==failLongPart){code=503;result="{}";return code;}if(allSilent||(silentPart&&longWhisperCalls==2)){code=200;result=new JSONObject().put("text","").put("segments",new JSONArray()).toString();return code;}}
     if(failWhisper){failWhisper=false;code=503;result="{}";return code;}
     JSONObject transcript=new JSONObject().put("text","hello world").put("segments",new JSONArray().put(new JSONObject().put("start",0.2).put("end",2).put("text","hello")).put(new JSONObject().put("start",3).put("end",badWhisper?25:5).put("text","world")));
     result=transcript.toString();code=200;return code;
    }
    speechChunks++;check(body.contains("gpt-transcribe")&&!body.contains("timestamp_granularities"),"experimental chunk request");
    if(speechChunks==2&&failSpeech){failSpeech=false;code=503;result="{}";return code;}
    code=200;result=new JSONObject().put("text",speechChunks==1?"hello":"world").toString();return code;
   }
   JSONObject request=new JSONObject(posted.toString("UTF-8"));check(Boolean.FALSE.equals(request.get("store")),"responses must disable storage");
   if(request.optJSONObject("text")!=null&&request.getJSONObject("text").optJSONObject("format")!=null&&sentenceMode){
    translation++;sentenceCalls++;
    JSONObject payload=new JSONObject(request.getJSONArray("input").getJSONObject(0).getString("content"));
    JSONArray entries=payload.getJSONArray("entries"),neighbor=payload.getJSONArray("context");
    check(request.getString("instructions").contains("neighboring context"),"translation explicitly uses sentence context");
    if(failSentenceSecond&&sentenceCalls==2){check(neighbor.length()>0,"batch edges include neighboring sentence context");code=503;result="{}";return code;}
    if(cancelSentence){cancelSentence=false;LabJobs.cancel(LabStore.get(context,"account",activeId));}
    if(changeSentenceSource){changeSentenceSource=false;LabStore.update(context,"account",activeId,v->v.cues.get(0).text="Changed source.");}
    JSONArray translated=new JSONArray();for(int i=0;i<entries.length();i++){
     JSONObject entry=entries.getJSONObject(i);String original=entry.getString("text");
     translated.put(new JSONObject().put("id",entry.optInt("id",-1)).put("translation",original.contains("There's one for rescuing")?"有一种无人机用于营救溺水的人。":"自然译文"+entry.optInt("id",-1)));
    }
    result=output(new JSONObject().put("cues",translated).toString()).toString();
   }
   else if(request.optJSONObject("text")!=null&&request.getJSONObject("text").optJSONObject("format")!=null){translation++;if(failTranslation){failTranslation=false;code=503;result="{}";return code;}check(request.getJSONObject("text").getJSONObject("format").get("strict").equals(true),"strict translation schema");result=output("{\"cues\":[{\"id\":0,\"translation\":\"你好\"},{\"id\":1,\"translation\":\"世界\"}]}").toString();}
   else{analysis++;requestedModel=request.getString("model");requestedReasoning=request.optJSONObject("reasoning")==null?"":request.getJSONObject("reasoning").optString("effort","");requestedVerbosity=request.optJSONObject("text")==null?"":request.getJSONObject("text").optString("verbosity","");requestedBudget=request.optInt("max_output_tokens",0);requestedQuestion=request.toString();check(request.toString().contains("\"type\":\"input_image\"")==expectImages,"only opted-in requests send screenshots");LabRecord r=LabStore.get(context,"account","video");check(r.bilingualComplete(),"bilingual subtitles persisted before every analysis request");if(failAnalysis){failAnalysis=false;code=503;result="{}";return code;}result=output("saved answer").toString();}
   code=200;return code;
  }catch(Exception e){throw new IOException(e);}}
  public InputStream getInputStream()throws IOException{getResponseCode();return new ByteArrayInputStream(url.getHost().equals("cdn.example")?new byte[]{1}:result.getBytes("UTF-8"));}
 }
 static void cancellationDuringAttach()throws Exception{
  LabJobs.Control ctl=new LabJobs.Control();Connection connection=new Connection(new URL("https://cdn.example/cancel"));
  java.util.concurrent.CountDownLatch checking=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
  Thread attaching=new Thread(){public boolean isInterrupted(){checking.countDown();try{release.await();}catch(InterruptedException ignored){}return false;}public void run(){try{ctl.attach(connection);}catch(LabJobs.Failure expected){}}};
  attaching.start();check(checking.await(2,java.util.concurrent.TimeUnit.SECONDS),"connection reaches the cancellation check");
  Thread cancelling=new Thread(ctl::cancel);cancelling.start();long until=System.nanoTime()+2_000_000_000L;
  try{while(cancelling.getState()!=Thread.State.BLOCKED&&cancelling.getState()!=Thread.State.TERMINATED){if(System.nanoTime()>until)throw new AssertionError("cancel thread did not start");Thread.sleep(1);}}
  finally{release.countDown();}attaching.join(2000);cancelling.join(2000);
  until=System.nanoTime()+2_000_000_000L;while(!connection.disconnected&&System.nanoTime()<until)Thread.sleep(1);
  check(ctl.cancelled&&connection.disconnected,"cancellation racing connection registration always disconnects the request");
 }
 static android.content.Context context;
 static LabRecord video(String id)throws Exception{activeId=id;LabRecord r=new LabRecord();r.scope="account";r.id=id;LabStore.remember(context,r);try(FileOutputStream out=new FileOutputStream(LabStore.video(context,r))){out.write(1);}return r;}
 static void badSegment(Object start,Object end)throws Exception{JSONObject raw=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",start).put("end",end).put("text","text")));try{LabOpenAi.parseSegments(raw,750,20000);throw new AssertionError("accepted bad segment");}catch(LabJobs.Failure expected){}}

 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(protocol->protocol.equals("https")?new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Connection(u);}}:null);
  context=new android.content.Context(new File(args[0]));LabRecord r=new LabRecord();r.scope="account";r.id="video";LabStore.remember(context,r);
  try(FileOutputStream out=new FileOutputStream(LabStore.video(context,r))){out.write(1);}
  LabJobs.generate(context,r);done(r);LabRecord partial=LabStore.get(context,r.scope,r.id);check(whisper==1&&speechChunks==0&&partial.cues.size()==2&&partial.transcriptionComplete&&!partial.bilingualComplete(),"Whisper default persists all original segments before failed translation");
  check(partial.asrModel.equals("whisper-1")&&partial.timing.equals("segments")&&partial.cues.get(0).startMs==950&&partial.cues.get(0).endMs==2750&&partial.cues.get(1).startMs==3750,"real segment times include original PTS offset");
  LabConfig.selected="gpt-transcribe";LabJobs.generate(context,r);done(r);LabRecord complete=LabStore.get(context,r.scope,r.id);check(whisper==1&&translation==2&&complete.bilingualComplete(),"translation retry reuses original Whisper even after engine preference changed");
  check(complete.generations.size()==3&&new JSONObject(complete.generations.get(0).report).getString("purpose").equals("transcription")&&new JSONObject(complete.generations.get(1).report).getString("status").equals("http_error"),"every successful and failed request report persists across retry");
  LabJobs.summarize(context,r,false);done(r);check(analysis==1&&LabStore.get(context,r.scope,r.id).bilingualComplete(),"summary failure retains bilingual subtitles");
  LabJobs.summarize(context,r,false);done(r);check(analysis==2&&LabStore.get(context,r.scope,r.id).summary.equals("saved answer"),"summary retry stores answer");
  LabJobs.summarize(context,r,false);done(r);check(analysis==2,"unchanged summary input is cached");
  LabJobs.ask(context,r,"question",false);done(r);check(whisper==1&&translation==2&&analysis==3&&LabStore.get(context,r.scope,r.id).messages.size()==2,"question reuses same bilingual Whisper subtitles");
  check(LabAudio.frameCalls==0,"subtitles-only summaries and questions never extract screenshots");
  expectImages=true;LabJobs.summarize(context,r,true);done(r);check(whisper==1&&translation==2&&analysis==4&&LabAudio.frameCalls==1&&LabStore.get(context,r.scope,r.id).visualSummary.equals("saved answer"),"visual analysis extracts screenshots and reuses Whisper subtitles");expectImages=false;
  LabRecord fallback=video("fallback");LabConfig.selected="gpt-transcribe";LabJobs.generate(context,fallback);done(fallback);partial=LabStore.get(context,fallback.scope,fallback.id);check(speechChunks==2&&partial.cues.size()==1&&!partial.transcriptionComplete&&partial.asrModel.equals("gpt-transcribe"),"experimental engine checkpoints each completed original chunk");
  LabConfig.selected="whisper-1";LabJobs.generate(context,fallback);done(fallback);check(speechChunks==3&&whisper==1&&LabStore.get(context,fallback.scope,fallback.id).bilingualComplete(),"unfinished fallback engine stays sticky across preference changes");
  LabRecord retry=video("whisper-retry");failWhisper=true;LabJobs.generate(context,retry);done(retry);check(whisper==2&&!LabStore.get(context,retry.scope,retry.id).transcriptionComplete,"whole Whisper failure leaves no original completion");
  LabConfig.selected="gpt-transcribe";LabJobs.generate(context,retry);done(retry);check(whisper==3&&speechChunks==3&&LabStore.get(context,retry.scope,retry.id).bilingualComplete(),"failed Whisper request retains engine for explicit retry");
  LabRecord invalid=video("invalid");LabConfig.selected="whisper-1";badWhisper=true;LabJobs.generate(context,invalid);done(invalid);LabRecord rejected=LabStore.get(context,invalid.scope,invalid.id);check(rejected.cues.isEmpty()&&!rejected.transcriptionComplete,"bad later segment never publishes a partial Whisper result");badWhisper=false;
  LabRecord legacy=video("legacy");LabStore.update(context,legacy.scope,legacy.id,x->{x.mediaHash="original-audio-hash";x.cues.add(new LabCue(0,750,10750,"legacy original",""));x.timing="chunks";});LabConfig.selected="whisper-1";int oldWhisper=whisper;LabJobs.generate(context,legacy);done(legacy);check(whisper==oldWhisper&&speechChunks==4&&LabStore.get(context,legacy.scope,legacy.id).asrModel.equals("gpt-transcribe"),"legacy chunk checkpoints infer their original engine");
  LabRecord changed=video("changed");LabStore.update(context,changed.scope,changed.id,x->{x.mediaHash="different-source";x.asrModel="gpt-transcribe";x.cues.add(new LabCue(0,750,10750,"old original",""));x.summary="old";x.visualSummary="old visual";x.messages.add(new LabRecord.Message("user","old question"));});LabJobs.generate(context,changed);done(changed);LabRecord replaced=LabStore.get(context,changed.scope,changed.id);check(whisper==oldWhisper+1&&replaced.asrModel.equals("whisper-1")&&replaced.summary.isEmpty()&&replaced.visualSummary.isEmpty()&&replaced.messages.isEmpty(),"changed source resets engine to new selection and clears stale generated context");
  activeId="video";
  LabRecord snap=r.copy();LabJobs.ask(context,r,"snapshot",false);r.scope="changed";r.id="changed";done(snap);check(LabStore.get(context,"changed","changed")==null&&LabStore.get(context,"account","video").messages.size()==4,"job account and ID are captured");
  check(LabAudio.frameCalls==1,"turning screenshots off after visual analysis skips extraction for follow-up questions");
  badSegment(-1,2);badSegment(0,21);badSegment(2,1);badSegment(Double.NaN,2);badSegment(0,Double.POSITIVE_INFINITY);badSegment("0",2);
  JSONObject unordered=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",2).put("end",3).put("text","one")).put(new JSONObject().put("start",1).put("end",4).put("text","two")));try{LabOpenAi.parseSegments(unordered,0,20000);throw new AssertionError("accepted unordered segments");}catch(LabJobs.Failure good){}
  JSONObject overlap=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",1).put("end",3).put("text","one")).put(new JSONObject().put("start",2).put("end",4).put("text","two")));
  check(LabOpenAi.parseSegments(overlap,0,20000).get(1).startMs==2000,"overlapping speech retains provider start times");
  JSONObject rounding=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",-.02).put("end",20.02).put("text","rounded")));
  List<LabCue> bounded=LabOpenAi.parseSegments(rounding,750,20000);check(bounded.get(0).startMs==750&&bounded.get(0).endMs==20750,"minor timestamp rounding is clipped to real uploaded audio bounds");
  check(LabOpenAi.outputText(output("actual output")).equals("actual output"),"parse real output items");
  reject(new JSONObject().put("status","incomplete").put("output",new JSONArray()));
  reject(new JSONObject().put("status","completed").put("output",new JSONArray().put(new JSONObject().put("type","message").put("content",new JSONArray().put(new JSONObject().put("type","refusal"))))));
  List<LabCue> expected=Arrays.asList(new LabCue(3,0,10,"a",""),new LabCue(7,10,20,"b",""));
  JSONObject valid=new JSONObject("{\"cues\":[{\"id\":7,\"translation\":\"乙\"},{\"id\":3,\"translation\":\"甲\"}]}");check(LabOpenAi.parseTranslations(valid,expected).get(3).equals("甲"),"translation IDs map independent of order");
  for(String bad:new String[]{"{\"cues\":[{\"id\":3,\"translation\":\"甲\"},{\"id\":3,\"translation\":\"乙\"}]}","{\"cues\":[{\"id\":3,\"translation\":\"甲\"},{\"id\":8,\"translation\":\"乙\"}]}","{\"cues\":[{\"id\":3,\"translation\":\"甲\"}]}","{\"cues\":[{\"id\":\"3\",\"translation\":\"甲\"},{\"id\":7,\"translation\":\"乙\"}]}"}){
   try{LabOpenAi.parseTranslations(new JSONObject(bad),expected);throw new AssertionError("accepted mismatched IDs");}catch(LabJobs.Failure good){}
  }
  activeId="video";LabConfig.answerModel="first-model";
  LabAiConfig.Snapshot options=LabAiConfig.load(context);options.summary=options.general.copy();options.summary.reasoning="high";options.summary.verbosity="low";options.summary.maxOutputTokens=8123;options.prompts.summary="captured prompt";options.prompts.visual="captured prompt with frames";LabConfig.configJson=options.json().toString();LabAudio.switchModel=true;expectImages=true;int beforeModel=analysis;
  LabJobs.summarize(context,snap,true,true);done(snap);check(analysis==beforeModel+1&&requestedModel.equals("first-model"),"explicit regeneration captures the model before extracting frames");
  check(requestedReasoning.equals("high")&&requestedVerbosity.equals("low")&&requestedBudget==8123&&requestedQuestion.contains("captured prompt"),"job captures prompts and parameters before frame extraction changes settings");
  LabRecord generated=LabStore.get(context,snap.scope,snap.id);String oldGeneration=generated.visualGeneration;
  check(!oldGeneration.isEmpty()&&new JSONObject(oldGeneration).getString("model").equals("first-model")&&new JSONObject(generated.lastGeneration).getString("status").equals("completed"),"matching generation config is archived with successful result");
  LabConfig.configJson="";
  LabAudio.switchModel=false;LabJobs.summarize(context,snap,true);done(snap);check(analysis==beforeModel+1,"changing the model does not invalidate a saved result");
  LabRecord otherEntry=new LabRecord();otherEntry.scope=snap.scope;otherEntry.id=snap.id;otherEntry.title="Updated title";otherEntry.sources.add("https://cdn.example/new-address.mp4");
  int oldSpeech=speech,oldTranslation=translation,oldFrames=LabAudio.frameCalls;LabConfig.keyAvailable=false;
  LabStore.clearWork(context);LabStore.removeVideo(context,snap);
  LabJobs.generate(context,otherEntry);done(otherEntry);LabJobs.summarize(context,otherEntry,false);done(otherEntry);LabJobs.summarize(context,otherEntry,true);done(otherEntry);
  check(analysis==beforeModel+1&&speech==oldSpeech&&translation==oldTranslation&&LabAudio.frameCalls==oldFrames&&LabJobs.status(otherEntry).equals("已完成"),"another entry with refreshed metadata reuses subtitles and both summaries without credentials or cached media");
  check(LabStore.get(context,snap.scope,snap.id).sources.equals(otherEntry.sources),"a new entry refreshes download URLs without replacing saved results");
  LabConfig.keyAvailable=true;failAnalysis=true;
  LabJobs.summarize(context,snap,true,true);done(snap);check(analysis==beforeModel+2&&LabStore.get(context,snap.scope,snap.id).visualSummary.equals("saved answer")&&!LabJobs.status(snap).equals("已完成"),"failed explicit regeneration preserves the saved summary");
  LabRecord afterFailure=LabStore.get(context,snap.scope,snap.id);
  check(afterFailure.visualGeneration.equals(oldGeneration)&&new JSONObject(afterFailure.lastGeneration).getString("status").equals("http_error"),"failed regeneration retains old result config and publishes failure diagnostics separately");
  check(afterFailure.summaries.size()==3&&afterFailure.summaries.get(1).kind.equals("visual")&&afterFailure.summaries.get(1).text.equals("saved answer")&&afterFailure.summaries.get(2).generation.equals(oldGeneration),"successful regeneration appends a result version and failure retains every old success");
  boolean sawFailed=false,sawSuccess=false;for(LabRecord.Generation g:afterFailure.generations){JSONObject report=new JSONObject(g.report);sawFailed|=report.getString("status").equals("http_error");sawSuccess|=report.getString("status").equals("completed");check(!g.report.contains("test-key")&&!g.report.contains("base64")&&!g.report.contains("data:image"),"persisted diagnostics exclude credentials and image payloads");}check(sawFailed&&sawSuccess,"complete diagnostic history retains success and failure");
  LabJobs.summarize(context,snap,true,true);done(snap);check(analysis==beforeModel+3&&requestedModel.equals("second-model")&&LabJobs.status(snap).equals("已完成"),"explicit retry uses the new model and reuses subtitles");expectImages=false;
  java.lang.reflect.Field executorField=LabJobs.class.getDeclaredField("WORKERS");executorField.setAccessible(true);
  java.util.concurrent.ThreadPoolExecutor executor=(java.util.concurrent.ThreadPoolExecutor)executorField.get(null);
  java.util.concurrent.CountDownLatch blocked=new java.util.concurrent.CountDownLatch(2),releaseJobs=new java.util.concurrent.CountDownLatch(1);
  Runnable blocker=()->{blocked.countDown();try{releaseJobs.await();}catch(InterruptedException e){throw new AssertionError(e);}};
  executor.execute(blocker);executor.execute(blocker);check(blocked.await(2,java.util.concurrent.TimeUnit.SECONDS),"both workers blocked before submission");
  LabConfig.secret="original-credential";LabConfig.answerModel="original-model";expectedCredential="original-credential";
  LabJobs.ask(context,snap,"queued snapshot",false);
  check(LabJobs.anyBusy("account")&&!LabJobs.anyBusy("another-account"),"busy ring respects account scope");
  LabConfig.secret="new-credential";LabConfig.answerModel="new-model";releaseJobs.countDown();done(snap);
  check(requestedModel.equals("original-model")&&requestedAuthorization.equals("Bearer original-credential")&&LabJobs.status(snap).equals("已完成"),"queued job keeps credential and model chosen at submission");
  expectedCredential="new-credential";LabJobs.ask(context,snap,"later snapshot",false);done(snap);
  check(requestedModel.equals("new-model")&&requestedAuthorization.equals("Bearer new-credential"),"later task uses newly selected configuration");
  LabRecord download=new LabRecord();download.scope="account";download.id="download";download.sources.add("https://cdn.example/video.mp4");LabJobs.download(context,download);done(download);check(LabStore.offline(context,download)&&LabStore.video(context,download).length()==1,"Android 6 compatible download saves media without API credentials");

  sentenceMode=true;LabConfig.sentence=true;sentenceCalls=0;
  LabRecord sentence=video("sentence-new");
  LabStore.update(context,sentence.scope,sentence.id,v->{v.transcriptionComplete=true;v.cues.add(new LabCue(0,0,2000,"There's one for",""));v.cues.add(new LabCue(1,2000,4000,"rescuing people when they're drowning.",""));});
  LabJobs.generate(context,sentence);done(sentence);
  LabRecord natural=LabStore.get(context,sentence.scope,sentence.id);
  check(natural.bilingualComplete()&&natural.cues.size()==2&&natural.sentenceCues.size()==1&&natural.sentenceCues.get(0).translation.equals("有一种无人机用于营救溺水的人。"),"new subtitle jobs save raw and complete natural sentence tracks");
  check(natural.sentenceCues.get(0).sourceIds.equals(Arrays.asList(0,1))&&!natural.sentenceTranslationPending,"saved sentence maps its source fragments");
  int completedCalls=translation;LabJobs.generate(context,sentence);done(sentence);check(translation==completedCalls,"completed subtitles never automatically retranslate");
  LabRecord many=video("sentence-existing");
  LabStore.update(context,many.scope,many.id,v->{v.transcriptionComplete=true;v.summary="keep summary";for(int i=0;i<14;i++)v.cues.add(new LabCue(i,i*2000,i*2000+1900,"Sentence "+i+".","旧译文"+i));v.sentenceCues=LabSubtitleReading.project(v.cues);v.sentenceSourceHash=LabSubtitleReading.fingerprint(v.cues);});
  LabRecord previous=LabStore.get(context,many.scope,many.id);String old=previous.sentenceCues.get(0).translation;
  sentenceCalls=0;failSentenceSecond=true;LabJobs.retranslateSentences(context,many);done(many);
  LabRecord failed=LabStore.get(context,many.scope,many.id);
  check(failed.sentenceTranslationPending&&failed.sentenceDraft.get(0).translation.equals("自然译文1")&&failed.sentenceCues.get(0).translation.equals(old)&&failed.summary.equals("keep summary"),"failed second batch retains prior readable track and saves checkpoint");
  failSentenceSecond=false;int beforeResume=sentenceCalls;LabConfig.sentence=false;LabJobs.retranslateSentences(context,many);done(many);
  LabRecord resumed=LabStore.get(context,many.scope,many.id);
  check(sentenceCalls==beforeResume+1&&!resumed.sentenceTranslationPending&&resumed.sentenceDraft.isEmpty()&&resumed.sentenceCues.get(13).translation.equals("自然译文14")&&resumed.cues.get(0).translation.equals("旧译文0")&&resumed.summary.equals("keep summary"),"retry resumes missing sentences with preference off and preserves raw/summary");
  cancelSentence=true;LabJobs.retranslateSentences(context,many);done(many);LabRecord cancelled=LabStore.get(context,many.scope,many.id);
  check(cancelled.sentenceTranslationPending&&cancelled.sentenceCues.get(0).translation.equals("自然译文1")&&!cancelled.error.isEmpty(),"cancelled retranslation preserves saved track");
  changeSentenceSource=true;LabJobs.retranslateSentences(context,many);done(many);LabRecord changedSentence=LabStore.get(context,many.scope,many.id);
  check(changedSentence.cues.get(0).text.equals("Changed source.")&&!changedSentence.error.isEmpty()&&!changedSentence.sentenceSourceHash.equals(LabSubtitleReading.fingerprint(changedSentence.cues)),"late translation cannot attach to changed source");
  sentenceMode=false;LabConfig.sentence=false;

  LabAudio.longAudio=true;LabConfig.selected="whisper-1";sentenceMode=true;LabRecord longVideo=video("long-video");longWhisperCalls=0;failLongPart=2;
  LabJobs.generate(context,longVideo);done(longVideo);LabRecord longFailed=LabStore.get(context,longVideo.scope,longVideo.id);
  check(longWhisperCalls==2&&!longFailed.transcriptionComplete&&longFailed.cues.isEmpty(),"later upload failure never publishes an incomplete long transcript");
  check(!new File(LabStore.work(context,longVideo),"whole-0.wav").exists()&&!new File(LabStore.work(context,longVideo),"whole-1.wav").exists(),"failed uploads clean their assembled WAVs");
  longWhisperCalls=0;failLongPart=0;LabJobs.generate(context,longVideo);done(longVideo);LabRecord longDone=LabStore.get(context,longVideo.scope,longVideo.id);
  check(longWhisperCalls==2&&longDone.bilingualComplete()&&longDone.cues.size()==4,"long video transcribes and translates all upload parts");
  check(longDone.cues.get(2).id==2&&longDone.cues.get(2).startMs==781700&&longDone.cues.get(3).endMs==786500,"merged subtitles have unique IDs and original late-part timing");
  JSONObject late=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",610).put("end",620).put("text","late speech")));
  check(LabOpenAi.parseSegments(late,900000,780000).get(0).startMs==1510000,"segment validation accepts speech after ten minutes");
  silentPart=true;longWhisperCalls=0;LabRecord withSilence=video("long-silence");LabJobs.generate(context,withSilence);done(withSilence);
  check(LabStore.get(context,withSilence.scope,withSilence.id).bilingualComplete(),"silent upload parts do not reject speech elsewhere in a long video");
  allSilent=true;longWhisperCalls=0;LabRecord emptyVideo=video("long-empty");LabJobs.generate(context,emptyVideo);done(emptyVideo);LabRecord emptyDone=LabStore.get(context,emptyVideo.scope,emptyVideo.id);
  check(!emptyDone.transcriptionComplete&&emptyDone.cues.isEmpty()&&emptyDone.error.contains("未识别"),"a wholly silent track remains a clear no-speech failure");
  silentPart=false;allSilent=false;
  LabAudio.longAudio=false;sentenceMode=false;

  LabRecord archive=new LabRecord();archive.scope="account";archive.id="all-messages";LabStore.remember(context,archive);LabStore.update(context,archive.scope,archive.id,v->{v.transcriptionComplete=true;v.cues.add(new LabCue(0,0,1000,"original","译文"));for(int i=0;i<40;i++){v.messages.add(new LabRecord.Message("user","question "+i));v.messages.add(new LabRecord.Message("assistant","answer "+i));}});
  LabJobs.ask(context,archive,"round 41",false);done(archive);LabRecord fullConversation=LabStore.get(context,archive.scope,archive.id);check(fullConversation.messages.size()==82&&fullConversation.messages.get(0).text.equals("question 0")&&fullConversation.messages.get(80).text.equals("round 41"),"more than forty rounds persist without deleting the oldest messages");
  LabRecord deleted=video("deleted-job");LabStore.delete(context,deleted.scope,deleted.id);LabJobs.generate(context,deleted);done(deleted);check(LabStore.get(context,deleted.scope,deleted.id)==null&&LabJobs.status(deleted).contains("删除"),"late job cannot recreate a deleted record");
  LabRecord cached=new LabRecord();cached.scope="account";cached.id="large-cache";LabStore.remember(context,cached);File source=new File(LabStore.work(context,cached),"source.mp4");try(RandomAccessFile f=new RandomAccessFile(source,"rw")){f.setLength(320L*1024*1024+1);}
  Class<?> jobClass=Class.forName("mi.tiktokmi.LabJobs$Job");java.lang.reflect.Constructor<?> constructor=jobClass.getDeclaredConstructor(android.content.Context.class,LabRecord.class,String.class);constructor.setAccessible(true);Object job=constructor.newInstance(context,cached,"download");java.lang.reflect.Method media=LabJobs.class.getDeclaredMethod("media",android.content.Context.class,LabRecord.class,jobClass);media.setAccessible(true);check(((File)media.invoke(null,context,cached,job)).equals(source)&&source.length()==320L*1024*1024+1,"complete cached media over 320 MiB is reused without a source URL or network");
  cancellationDuringAttach();
 }
}'''


SCHEDULING_HARNESS = r'''package mi.tiktokmi;
import java.io.*;import java.net.*;import java.util.*;import java.util.concurrent.*;import javax.net.ssl.*;import org.json.*;
public class Test {
 static android.content.Context context;static String speechId="";static int speech;
 static final Map<String,Gate> gates=new ConcurrentHashMap<>();
 static class Gate {
  final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
  volatile boolean interrupted,fail,images;volatile Thread thread;volatile int requests;volatile String model="",authorization="";
 }
 static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
 static void await(CountDownLatch latch,String message)throws Exception{check(latch.await(3,TimeUnit.SECONDS),message);}
 static void done(LabRecord r)throws Exception{long end=System.nanoTime()+3_000_000_000L;while(LabJobs.busy(r)){check(System.nanoTime()<end,"job timeout: "+r.id);Thread.sleep(2);}}
 static Gate gate(String purpose,String id,boolean ready){Gate g=new Gate();if(ready)g.release.countDown();gates.put(purpose+"/"+id,g);return g;}
 static LabRecord record(String id,boolean original,boolean translated)throws Exception{
  LabRecord r=new LabRecord();r.scope="account";r.id=id;r.title=id;LabStore.remember(context,r);
  try(FileOutputStream out=new FileOutputStream(LabStore.video(context,r))){out.write(1);}
  return LabStore.update(context,r.scope,r.id,v->{if(original){v.transcriptionComplete=true;v.asrModel="whisper-1";v.cues.add(new LabCue(0,0,1000,"English "+id+".",translated?"译文":""));}});
 }
 static void result(LabRecord r,boolean visual)throws Exception{LabRecord saved=LabStore.get(context,r.scope,r.id);check((visual?saved.visualSummary:saved.summary).equals("answer-"+r.id),"answer stays with its video: "+r.id);check(LabJobs.status(r).equals("已完成"),"successful status: "+r.id);}
 static LabJobs.Task dependency(LabRecord r){for(LabJobs.Task t:LabJobs.tasks(r.scope))if(t.id.equals(r.id)&&t.state==LabJobs.State.DEPENDENT)return t;throw new AssertionError("missing dependency");}
 static JSONObject output(String text)throws Exception{return new JSONObject().put("status","completed").put("output",new JSONArray().put(new JSONObject().put("type","message").put("content",new JSONArray().put(new JSONObject().put("type","output_text").put("text",text)))));}
 static class Connection extends HttpsURLConnection {
  final ByteArrayOutputStream posted=new ByteArrayOutputStream();String result;int code=200;
  Connection(URL u){super(u);}
  public void connect(){}public void disconnect(){}public boolean usingProxy(){return false;}
  public String getCipherSuite(){return "test";}public java.security.cert.Certificate[] getLocalCertificates(){return null;}public java.security.cert.Certificate[] getServerCertificates(){return null;}
  public OutputStream getOutputStream(){return posted;}
  public synchronized int getResponseCode()throws IOException{
   if(result!=null)return code;
   try{
    check(url.getHost().equals("api.openai.com"),"all network uses a simulated API connection");
    if(url.getPath().endsWith("transcriptions")){speech++;result=new JSONObject().put("segments",new JSONArray().put(new JSONObject().put("start",0).put("end",1).put("text","English "+speechId+"."))).toString();return code;}
    JSONObject body=new JSONObject(posted.toString("UTF-8"));String content=body.getJSONArray("input").getJSONObject(0).getString("content");
    boolean translation=body.optJSONObject("text")!=null&&body.getJSONObject("text").optJSONObject("format")!=null;
    String id;JSONArray entries=null;
    if(translation){entries=new JSONObject(content).getJSONArray("entries");String original=entries.getJSONObject(0).getString("text");id=original.substring("English ".length(),original.length()-1);}
    else id=content.substring("Video title: ".length(),content.indexOf('\n'));
    Gate g=gates.get((translation?"translation/":"summary/")+id);check(g!=null,"registered request for "+id);g.requests++;g.thread=Thread.currentThread();g.model=body.getString("model");g.authorization=getRequestProperty("Authorization");g.images=body.toString().contains("input_image");g.entered.countDown();
    try{check(g.release.await(3,TimeUnit.SECONDS),"response timeout: "+id);}catch(InterruptedException e){g.interrupted=true;throw new IOException(e);}
    if(g.fail){code=503;result="{}";return code;}
    if(translation){JSONArray cues=new JSONArray();for(int i=0;i<entries.length();i++)cues.put(new JSONObject().put("id",entries.getJSONObject(i).get("id")).put("translation","译文"));result=output(new JSONObject().put("cues",cues).toString()).toString();}
    else result=output("answer-"+id).toString();return code;
   }catch(Exception e){throw new IOException(e);}
  }
  public InputStream getInputStream()throws IOException{getResponseCode();return new ByteArrayInputStream(result.getBytes("UTF-8"));}
 }
 public static void main(String[] args)throws Exception{
  URL.setURLStreamHandlerFactory(protocol->protocol.equals("https")?new URLStreamHandler(){protected URLConnection openConnection(URL u){return new Connection(u);}}:null);
  context=new android.content.Context(new File(args[0]));
  Gate ga=gate("summary","A",false),gb=gate("summary","B",false),gc=gate("summary","C",true);
  LabRecord a=record("A",true,true),b=record("B",true,true),c=record("C",true,true);
  LabJobs.summarize(context,a,false);await(ga.entered,"A starts");LabJobs.summarize(context,b,false);await(gb.entered,"B starts before A finishes");
  check(ga.thread!=gb.thread&&LabJobs.busy(a)&&LabJobs.busy(b),"two distinct videos execute concurrently");LabJobs.summarize(context,c,false);
  check(gc.entered.getCount()==1&&LabJobs.activity("account").contains("等待中 1")&&LabJobs.tasks("other-account").isEmpty(),"third waits and snapshots respect account scope");
  gb.release.countDown();done(b);await(gc.entered,"C starts after B");done(c);result(b,false);result(c,false);check(LabJobs.busy(a)&&!ga.interrupted,"later videos finish without cancelling A");ga.release.countDown();done(a);result(a,false);

  Gate gd=gate("summary","D",false),ge=gate("summary","E",false);LabRecord d=record("D",true,true),e=record("E",true,true);
  LabJobs.summarize(context,d,false);await(gd.entered,"D starts");LabJobs.summarize(context,e,false);await(ge.entered,"E starts");List<LabRecord> queued=new ArrayList<>();
  for(int i=0;i<6;i++){String id="Q"+i;gate("summary",id,true);LabRecord r=record(id,true,true);queued.add(r);check(LabJobs.summarize(context,r,false),"accept queued task");}
  LabRecord overflow=record("overflow",true,true);gate("summary","overflow",true);check(!LabJobs.summarize(context,overflow,false)&&LabJobs.status(overflow).contains("队列已满"),"overflow rejects new work");
  LabJobs.cancel(queued.get(0));check(!LabJobs.busy(queued.get(0)),"queued cancellation finishes immediately");check(LabJobs.summarize(context,overflow,false),"cancel immediately frees admission and executor capacity");
  gd.release.countDown();ge.release.countDown();done(d);done(e);for(LabRecord r:queued)done(r);done(overflow);result(overflow,false);check(gates.get("summary/Q0").requests==0&&!gd.interrupted&&!ge.interrupted,"queued cancel only affects the selected task");

  speechId="chain";Gate translation=gate("translation","chain",false),summary=gate("summary","chain",true);LabRecord chain=record("chain",false,false);
  LabConfig.secret="subtitle-credential";LabJobs.generate(context,chain);await(translation.entered,"subtitles reach translation after transcription");
  LabConfig.secret="summary-credential";LabConfig.answerModel="captured-model";
  check(LabJobs.canSummarize(chain)&&LabJobs.summarize(context,chain,true),"summary can follow busy subtitles");dependency(chain);
  check(!LabJobs.canSummarize(chain)&&!LabJobs.summarize(context,chain,true)&&summary.requests==0,"duplicate clicks never add a second dependent summary or run early");
  LabConfig.secret="later-credential";LabConfig.answerModel="later-model";translation.release.countDown();done(chain);result(chain,true);
  check(speech==1&&translation.requests==1&&summary.requests==1&&summary.images&&LabAudio.frameCalls==1,"chained summary reuses a single transcription and translation, with explicitly selected frames");
  check(summary.model.equals("captured-model")&&summary.authorization.equals("Bearer summary-credential"),"dependent summary captures its own configuration and credential at click time");

  Gate fail=gate("translation","failure",false),notStarted=gate("summary","failure",true);fail.fail=true;LabRecord failed=record("failure",true,false);
  LabJobs.generate(context,failed);await(fail.entered,"failing subtitle stage starts");check(LabJobs.summarize(context,failed,false),"register dependency before failure");fail.release.countDown();done(failed);
  check(notStarted.requests==0&&!LabStore.get(context,failed.scope,failed.id).error.isEmpty(),"failed subtitles never start paid summary");
  for(LabJobs.Task t:LabJobs.tasks(failed.scope))if(t.id.equals(failed.id))check(!t.busy,"failed chain releases both tasks");

  Gate cancelTranslation=gate("translation","cancel",false),cancelSummary=gate("summary","cancel",true);LabRecord cancel=record("cancel",true,false);
  LabJobs.generate(context,cancel);await(cancelTranslation.entered,"cancellable subtitles start");LabJobs.summarize(context,cancel,false);LabJobs.Task stale=dependency(cancel);LabJobs.cancel(stale);
  check(LabJobs.busy(cancel)&&!cancelTranslation.interrupted&&LabJobs.canSummarize(cancel),"cancelling pending summary leaves subtitles running");LabJobs.summarize(context,cancel,false);LabJobs.cancel(stale);
  check(!LabJobs.canSummarize(cancel),"stale cancellation cannot cancel the replacement dependency");LabJobs.cancel(cancel);done(cancel);
  check(cancelSummary.requests==0&&cancelTranslation.interrupted,"whole-video cancellation stops its active request and dependent summary");
  Gate reuse=gate("summary","reuse",true);LabRecord next=record("reuse",true,true);LabJobs.summarize(context,next,false);done(next);result(next,false);check(!reuse.interrupted,"reused worker is not interrupted by a finished task");

  Gate ha=gate("translation","handoffA",false),hb=gate("translation","handoffB",false);gate("summary","handoffA",true);gate("summary","handoffB",true);
  LabRecord handoffA=record("handoffA",true,false),handoffB=record("handoffB",true,false);LabJobs.generate(context,handoffA);await(ha.entered,"first handoff starts");LabJobs.generate(context,handoffB);await(hb.entered,"second handoff starts");
  LabJobs.summarize(context,handoffA,false);LabJobs.summarize(context,handoffB,false);List<LabRecord> handoffQueue=new ArrayList<>();
  for(int i=0;i<4;i++){String id="handoffQ"+i;gate("summary",id,true);LabRecord item=record(id,true,true);handoffQueue.add(item);LabJobs.summarize(context,item,false);}
  CountDownLatch completing=new CountDownLatch(1),returnWorker=new CountDownLatch(1);java.util.concurrent.atomic.AtomicBoolean paused=new java.util.concurrent.atomic.AtomicBoolean();
  Runnable listener=()->{if(Thread.currentThread()==ha.thread&&LabJobs.kind(handoffA).equals("summary")&&paused.compareAndSet(false,true)){completing.countDown();try{check(returnWorker.await(3,TimeUnit.SECONDS),"release completing worker");}catch(InterruptedException ex){throw new AssertionError(ex);}}};
  LabJobs.addListener(listener);
  try{
   ha.release.countDown();await(completing,"first subtitle worker queues successor before returning");
   Gate newcomer=gate("summary","handoffNew",true);LabRecord arriving=record("handoffNew",true,true);check(LabJobs.summarize(context,arriving,false),"accept new video while a completed worker returns");
   hb.release.countDown();long end=System.nanoTime()+3_000_000_000L;while(!LabJobs.kind(handoffB).equals("summary")){check(System.nanoTime()<end,"second subtitle handoff finishes");Thread.sleep(2);}
   check(LabJobs.busy(handoffB),"reserved successor is never rejected during a simultaneous worker handoff");
   returnWorker.countDown();done(handoffA);done(handoffB);done(arriving);result(handoffA,false);result(handoffB,false);result(arriving,false);for(LabRecord item:handoffQueue)done(item);
  }finally{returnWorker.countDown();LabJobs.removeListener(listener);}
 }
}'''


class LabJobsRuntimeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_shared_subtitle_pipeline_retry_and_response_validation(self):
        self.run_harness(HARNESS)

    @unittest.skipUnless(shutil.which("javac") and shutil.which("java"), "JDK required")
    def test_cross_video_concurrency_subtitle_dependencies_and_cancellation(self):
        self.run_harness(SCHEDULING_HARNESS)

    def run_harness(self, harness):
        json_object = JSON_OBJECT.replace("public JSONObject(){}", '''public Object get(String k){return data.get(k);}public JSONObject optJSONObject(String k){Object v=data.get(k);return v instanceof JSONObject?(JSONObject)v:null;}public JSONObject getJSONObject(String k){return (JSONObject)data.get(k);}public JSONArray getJSONArray(String k){return (JSONArray)data.get(k);}public String optString(String k){return optString(k,"");}public JSONObject(){}''')
        json_object = json_object.replace("public JSONObject(){}", "public Object opt(String k){return data.get(k);}public boolean has(String k){return data.containsKey(k);}public java.util.Iterator<String> keys(){return data.keySet().iterator();}public Object remove(String k){return data.remove(k);}public int length(){return data.size();}public JSONObject(){}")
        json_object = json_object.replace("return Long.valueOf(token);", "if(token.indexOf('.')>=0)return Double.valueOf(token);return Long.valueOf(token);")
        json_array = JSON_ARRAY.replace("final List<Object>", "public Object get(int i){return data.get(i);}public JSONObject getJSONObject(int i){return (JSONObject)data.get(i);}final List<Object>")
        sources = {
            "org/json/JSONObject.java": json_object,
            "org/json/JSONArray.java": json_array,
            "android/content/Context.java": """package android.content;import java.io.File;public class Context{final File root;public Context(File root){this.root=root;}public Context getApplicationContext(){return this;}public File getFilesDir(){return new File(root,"files");}public File getCacheDir(){return new File(root,"cache");}}""",
            "android/os/Looper.java": "package android.os;public class Looper{public static Looper getMainLooper(){return new Looper();}}",
            "android/os/Handler.java": "package android.os;public class Handler{public Handler(Looper l){}public void post(Runnable r){r.run();}}",
            "android/content/SharedPreferences.java": "package android.content;public class SharedPreferences{public boolean getBoolean(String k,boolean d){return mi.tiktokmi.TestConfig.sentence();}public String getString(String k,String d){return mi.tiktokmi.TestConfig.option(k,d);}public Editor edit(){return new Editor();}public class Editor{public Editor putString(String k,String v){return this;}public boolean commit(){return true;}}}",
            "mi/tiktokmi/TestConfig.java": "package mi.tiktokmi;public class TestConfig{public static boolean sentence(){return LabConfig.sentence;}public static String option(String k,String d){return k.equals(\"ai_config_v1\")?LabConfig.configJson:d;}}",
            "mi/tiktokmi/LabConfig.java": "package mi.tiktokmi;class LabConfig{static String configJson=\"\";static boolean sentence=false;static android.content.SharedPreferences prefs(android.content.Context c){return new android.content.SharedPreferences();}static boolean keyAvailable=true;static String selected=\"whisper-1\",answerModel=\"test-model\",secret=\"test-key\";static String transcriber(android.content.Context c){return selected;}static String key(android.content.Context c){if(!keyAvailable)throw new IllegalStateException();return secret;}static String model(android.content.Context c){return answerModel;}}",
            "mi/tiktokmi/LabAudio.java": """package mi.tiktokmi;import java.io.*;import java.util.*;import org.json.*;class LabAudio{
             static class Chunk{int id;long startMs,endMs;File file;Chunk(int id,File f){this.id=id;startMs=750+id*10000;endMs=startMs+10000;file=f;}}
             static class Audio{String hash="original-audio-hash";long duration=20750;List<Chunk> chunks;Audio(File f){chunks=Arrays.asList(new Chunk(0,f),new Chunk(1,f));}}
             static Audio decode(File f,File work,LabJobs.Control ctl)throws Exception{File wav=new File(work,"test.wav");try(FileOutputStream out=new FileOutputStream(wav)){out.write(new byte[100]);}return new Audio(wav);}
             static boolean longAudio;
             static List<Chunk> whisperParts(Audio audio,File work,LabJobs.Control ctl)throws Exception{List<Chunk> parts=new ArrayList<>();for(int i=0;i<(longAudio?2:1);i++){File f=new File(work,"whole-"+i+".wav");try(RandomAccessFile out=new RandomAccessFile(f,"rw")){out.setLength(640044);}Chunk part=new Chunk(i,f);part.startMs=longAudio?1500+i*780000L:750;part.endMs=part.startMs+20000;parts.add(part);}return parts;}
             static int frameCalls;static boolean switchModel;
             static JSONArray frames(File f,long duration,LabJobs.Control ctl)throws Exception{frameCalls++;if(switchModel){LabConfig.answerModel="second-model";LabAiConfig.Snapshot changed=LabAiConfig.defaults("second-model");changed.prompts.summary="later prompt";LabConfig.configJson=changed.json().toString();}return new JSONArray().put(new JSONObject().put("type","input_image").put("image_url","data:image/jpeg;base64,test"));}
             static byte[] read(File f,int max)throws IOException{return java.nio.file.Files.readAllBytes(f.toPath());}
            }""",
            "mi/tiktokmi/Test.java": harness,
        }
        for name in ("LabCue", "LabRecord", "LabStore", "LabJobs", "LabOpenAi", "LabSubtitleReading", "LabAiConfig", "LabModels"):
            sources[f"mi/tiktokmi/{name}.java"] = (ROOT / f"inject/java/mi/tiktokmi/{name}.java").read_text()
        with_network(sources)
        with tempfile.TemporaryDirectory() as directory:
            work = pathlib.Path(directory)
            for name, source in sources.items():
                target = work / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_text(source)
            compiled = subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(work)] + [str(work / name) for name in sources], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            result = subprocess.run(["java", "-cp", str(work), "mi.tiktokmi.Test", str(work / "app")], capture_output=True, text=True, timeout=30)
            self.assertEqual(result.returncode, 0, result.stdout + result.stderr)


if __name__ == "__main__":
    unittest.main()
