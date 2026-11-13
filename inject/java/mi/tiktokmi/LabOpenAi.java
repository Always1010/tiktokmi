package mi.tiktokmi;

import org.json.JSONArray;
import org.json.JSONObject;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Small, bounded official OpenAI HTTP client. No CDN request uses these credentials. */
final class LabOpenAi {
    private final String key;
    private final LabAiConfig.Snapshot config;
    private JSONObject report=new JSONObject();
    private final List<JSONObject> reports=new ArrayList<>();
    private final LabJobs.Control control;
    LabOpenAi(String key,String model,LabJobs.Control ctl)throws LabJobs.Failure{this(key,LabAiConfig.defaults(model),ctl);}
    LabOpenAi(String key,LabAiConfig.Snapshot snapshot,LabJobs.Control ctl)throws LabJobs.Failure{
        if(key==null||key.trim().isEmpty()||key.indexOf('\r')>=0||key.indexOf('\n')>=0)throw new LabJobs.Failure("请先在实验设置中保存 OpenAI API 密钥");
        try{config=snapshot.copy();LabAiConfig.validate(config);}catch(IllegalArgumentException e){throw new LabJobs.Failure(e.getMessage());}
        this.key=key.trim();control=ctl;
    }
    JSONObject lastReport(){try{return new JSONObject(report.toString());}catch(Exception e){return new JSONObject();}}
    List<String> drainReports(){
        List<String> result=new ArrayList<>();
        for(JSONObject value:reports)result.add(value.toString());
        reports.clear();return result;
    }
    private HttpsURLConnection connection(String path,String type)throws Exception{
        control.check();HttpsURLConnection c=(HttpsURLConnection)new URL("https://api.openai.com/v1/"+path).openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(20000);c.setReadTimeout(90000);c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Authorization","Bearer "+key);c.setRequestProperty("Content-Type",type);c.setRequestProperty("Accept","application/json");control.attach(c);return c;
    }
    String transcribe(File file)throws Exception{
        JSONObject previous=report;
        try{
            JSONObject response=uploadAudio(file,"gpt-transcribe",false);String text=response.optString("text","").trim();
            if(text.length()>16000)throw new LabJobs.Failure("原文分块超过长度限制");return text;
        }catch(Exception invalid){if(report!=previous)failReport(invalid);throw invalid;}
    }
    List<LabCue> transcribeWhisper(File file,long offsetMs,double extentMs)throws Exception{
        JSONObject previous=report;
        try{return parseSegments(uploadAudio(file,"whisper-1",true),offsetMs,extentMs);}
        catch(Exception invalid){if(report!=previous)failReport(invalid);throw invalid;}
    }
    private JSONObject uploadAudio(File file,String transcriber,boolean timestamps)throws Exception{
        if(file.length()<46||file.length()>24*1024*1024)throw new LabJobs.Failure("音频大小无效");
        String boundary="MiLab"+UUID.randomUUID().toString().replace("-","");
        LinkedHashMap<String,String> fields=new LinkedHashMap<>();fields.put("model",transcriber);
        if(timestamps){fields.put("response_format","verbose_json");fields.put("timestamp_granularities[]","segment");}
        StringBuilder head=new StringBuilder();for(Map.Entry<String,String> field:fields.entrySet())head.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"").append(field.getKey()).append("\"\r\n\r\n").append(field.getValue()).append("\r\n");
        head.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"file\"; filename=\"audio.wav\"\r\nContent-Type: audio/wav\r\n\r\n");
        byte[] prefix=head.toString().getBytes(StandardCharsets.UTF_8),suffix=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
        final long started=System.nanoTime();
        report=new JSONObject().put("purpose","transcription").put("model",transcriber).put("at",System.currentTimeMillis())
            .put("status","starting").put("audioBytes",file.length()).put("requestId","");
        reports.add(report);HttpsURLConnection c=null;
        try{
            c=connection("audio/transcriptions","multipart/form-data; boundary="+boundary);report.put("status","requesting");
            if(timestamps)c.setReadTimeout(180000);c.setFixedLengthStreamingMode(prefix.length+file.length()+suffix.length);
            try(OutputStream out=c.getOutputStream();InputStream in=new FileInputStream(file)){out.write(prefix);byte[] b=new byte[16384];int n;while((n=in.read(b))!=-1){control.check();out.write(b,0,n);}out.write(suffix);}
            JSONObject result=read(c);report.put("status","completed");return result;
        }catch(Exception e){failReport(e);throw e;}
        finally{report.put("elapsedMs",Math.max(0,(System.nanoTime()-started)/1000000));if(c!=null){control.detach(c);c.disconnect();}}
    }
    static List<LabCue> parseSegments(JSONObject response,long offsetMs,double extentMs)throws Exception{
        if(offsetMs<0||Double.isNaN(extentMs)||Double.isInfinite(extentMs)||extentMs<=0||extentMs>Long.MAX_VALUE-offsetMs)throw new LabJobs.Failure("原始音频时间范围无效");
        JSONArray segments=response.getJSONArray("segments");
        if(segments.length()>2000)throw new LabJobs.Failure("Whisper 字幕段数超过限制");
        List<LabCue> cues=new ArrayList<>();double previousStart=-0.25;int characters=0;
        for(int i=0;i<segments.length();i++){
            JSONObject segment=segments.getJSONObject(i);Object rawStart=segment.get("start"),rawEnd=segment.get("end"),rawText=segment.get("text");
            if(!(rawStart instanceof Number)||!(rawEnd instanceof Number)||!(rawText instanceof String))throw new LabJobs.Failure("Whisper 字幕格式无效，请重试");
            double start=((Number)rawStart).doubleValue(),end=((Number)rawEnd).doubleValue();String text=((String)rawText).trim();
            if(Double.isNaN(start)||Double.isInfinite(start)||Double.isNaN(end)||Double.isInfinite(end)||start<-.25||end<=start||start<previousStart||end*1000>extentMs+250)throw new LabJobs.Failure("Whisper 返回的字幕时间超出原始音轨或顺序无效，请重试");
            previousStart=start;characters+=text.length();if(text.length()>16000||characters>150000)throw new LabJobs.Failure("Whisper 字幕文字超过限制");
            long begin=offsetMs+Math.round(Math.max(0,Math.min(extentMs,start*1000))),finish=offsetMs+Math.round(Math.max(0,Math.min(extentMs,end*1000)));
            if(finish<=begin)throw new LabJobs.Failure("Whisper 字幕时间范围过短，请重试");
            if(!text.isEmpty())cues.add(new LabCue(cues.size(),begin,finish,text,""));
        }
        return cues;
    }
    Map<Integer,String> translate(List<LabCue> cues)throws Exception{
        return translate(cues,cues);
    }
    Map<Integer,String> translate(List<LabCue> cues,List<LabCue> all)throws Exception{
        String answer=response(translationRequest(config,cues,all),"translation",cues.size());
        try{return parseTranslations(new JSONObject(answer),cues);}
        catch(Exception invalid){report.put("status","failed").put("errorCode","invalid_translation");throw invalid;}
    }
    private static JSONObject translationRequest(LabAiConfig.Snapshot config,List<LabCue> cues,List<LabCue> all)throws Exception{
        JSONArray ids=new JSONArray(),input=new JSONArray();
        for(LabCue cue:cues){ids.put(cue.id);input.put(new JSONObject().put("id",cue.id).put("text",cue.text));}
        JSONArray context=new JSONArray();Set<Integer> requested=new HashSet<>();for(LabCue cue:cues)requested.add(cue.id);
        int first=all.size(),last=-1;
        for(int i=0;i<all.size();i++)if(requested.contains(all.get(i).id)){first=Math.min(first,i);last=i;}
        for(int i=Math.max(0,first-2);i<Math.min(all.size(),last+3);i++)if(!requested.contains(all.get(i).id))context.put(new JSONObject().put("id",all.get(i).id).put("text",all.get(i).text).put("position",i<first?"before":"after"));
        JSONObject item=new JSONObject().put("type","object").put("additionalProperties",false).put("properties",new JSONObject().put("id",new JSONObject().put("type","integer").put("enum",ids)).put("translation",new JSONObject().put("type","string"))).put("required",new JSONArray().put("id").put("translation"));
        JSONObject schema=new JSONObject().put("type","object").put("additionalProperties",false).put("properties",new JSONObject().put("cues",new JSONObject().put("type","array").put("items",item))).put("required",new JSONArray().put("cues"));
        JSONObject format=new JSONObject().put("type","json_schema").put("name","bilingual_cues").put("strict",true).put("schema",schema);
        JSONObject payload=new JSONObject().put("entries",input).put("context",context);
        JSONObject request=base(config,"translation",new JSONArray().put(message("user",payload.toString())));
        JSONObject text=request.optJSONObject("text");if(text==null)text=new JSONObject();
        request.put("text",text.put("format",format));return request;
    }
    static Map<Integer,String> parseTranslations(JSONObject object,List<LabCue> cues)throws Exception {
        JSONArray result=object.getJSONArray("cues");Set<Integer> expected=new HashSet<>();for(LabCue cue:cues)if(!expected.add(cue.id))throw new LabJobs.Failure("字幕编号重复，请重新生成");
        if(result.length()!=expected.size())throw new LabJobs.Failure("翻译字幕数量不匹配，请重试");
        Map<Integer,String> mapped=new HashMap<>();
        for(int i=0;i<result.length();i++){
            JSONObject item=result.getJSONObject(i);Object raw=item.get("id");if(!(raw instanceof Number)||((Number)raw).doubleValue()!=((Number)raw).intValue())throw new LabJobs.Failure("翻译字幕编号无效，请重试");int id=((Number)raw).intValue();
            Object rawText=item.get("translation");if(!(rawText instanceof String))throw new LabJobs.Failure("翻译字幕内容无效，请重试");String text=((String)rawText).trim();if(!expected.contains(id)||mapped.containsKey(id)||text.isEmpty()||text.length()>16000)throw new LabJobs.Failure("翻译字幕编号或内容无效，请重试");mapped.put(id,text);
        }
        return mapped;
    }
    String analyze(LabRecord record,String question,JSONArray frames)throws Exception{
        return response(analysisRequest(config,record,question,frames),question==null?"summary":"question",LabSubtitleReading.savedValid(record)?record.sentenceCues.size():record.cues.size());
    }
    static JSONObject preview(LabAiConfig.Snapshot snapshot,LabRecord record,String question,boolean visual)throws Exception{
        LabAiConfig.Snapshot captured=snapshot.copy();LabAiConfig.validate(captured);
        JSONArray frames=visual?new JSONArray().put(new JSONObject().put("type","input_image").put("detail","low").put("image_url","[离线预览：生成时附加抽样画面，此处不包含图片数据]")):null;
        return analysisRequest(captured,record.copy(),question,frames);
    }
    private static JSONObject analysisRequest(LabAiConfig.Snapshot config,LabRecord record,String question,JSONArray frames)throws Exception{
        StringBuilder text=new StringBuilder("Video title: ").append(limit(record.title,2000)).append("\nPersisted bilingual subtitles (milliseconds; timing="+record.timing+"):\n");
        List<LabCue> evidence=record.cues;
        if(LabSubtitleReading.savedValid(record)){evidence=record.sentenceCues;text.append("Sentence boundaries inside original segments have estimated timestamps.\n");}
        for(LabCue cue:evidence){text.append('[').append(cue.startMs).append('-').append(cue.endMs).append("] ").append(cue.text).append(" | ").append(cue.translation).append('\n');if(text.length()>150000)throw new LabJobs.Failure("字幕上下文超过限制");}
        JSONArray input=new JSONArray();input.put(message("user",text.toString()));
        if(question!=null){
            String previous=frames!=null&&!record.visualSummary.isEmpty()?record.visualSummary:record.summary;
            if(!previous.isEmpty())input.put(message("assistant",limit(previous,8000)));
            int start=Math.max(0,record.messages.size()-8);for(int i=start;i<record.messages.size();i++){LabRecord.Message m=record.messages.get(i);if("user".equals(m.role)||"assistant".equals(m.role))input.put(message(m.role,limit(m.text,4000)));}
        }
        JSONArray content=new JSONArray().put(new JSONObject().put("type","input_text").put("text",question==null?(frames==null?config.prompts.summary:config.prompts.visual):limit(question,4000)));
        if(frames!=null)for(int i=0;i<frames.length();i++)content.put(frames.get(i));
        input.put(new JSONObject().put("role","user").put("content",content));
        return base(config,question==null?"summary":"question",input);
    }
    private static JSONObject message(String role,String text)throws Exception{return new JSONObject().put("role",role).put("content",text);}
    private static JSONObject base(LabAiConfig.Snapshot config,String purpose,JSONArray input)throws Exception{
        LabAiConfig.Options o=config.resolve(purpose);
        JSONObject request=new JSONObject().put("model",o.model).put("store",false).put("instructions",LabAiConfig.instructions(config.prompts,purpose)).put("input",input);
        if(o.maxOutputTokens>0)request.put("max_output_tokens",o.maxOutputTokens);
        if(!o.reasoning.isEmpty())request.put("reasoning",new JSONObject().put("effort",o.reasoning));
        if(!o.verbosity.isEmpty())request.put("text",new JSONObject().put("verbosity",o.verbosity));
        if(o.temperature!=null)request.put("temperature",o.temperature);
        if(o.topP!=null)request.put("top_p",o.topP);
        return request;
    }
    private String response(JSONObject request,String purpose,int subtitleCount)throws Exception{
        final long started=System.nanoTime();
        report=new JSONObject().put("purpose",purpose).put("model",request.getString("model")).put("configFingerprint",config.fingerprint()).put("at",System.currentTimeMillis()).put("status","starting").put("config",config.json()).put("requestId","");
        reports.add(report);
        JSONArray inputs=request.getJSONArray("input");int imageCount=0,inputTextCharacters=0;
        for(int i=0;i<inputs.length();i++){
            JSONObject message=inputs.getJSONObject(i);Object content=message.opt("content");
            if(content instanceof String)inputTextCharacters+=((String)content).length();
            if(content instanceof JSONArray){JSONArray parts=(JSONArray)content;for(int j=0;j<parts.length();j++){JSONObject part=parts.optJSONObject(j);if(part==null)continue;if("input_image".equals(part.optString("type")))imageCount++;else if("input_text".equals(part.optString("type")))inputTextCharacters+=part.optString("text","").length();}}
        }
        report.put("subtitleCount",subtitleCount).put("imageCount",imageCount).put("mode",imageCount>0?"visual":"subtitles").put("inputMessageCount",inputs.length()).put("historyMessageCount","question".equals(purpose)?Math.max(0,inputs.length()-2):0).put("inputTextCharacters",inputTextCharacters);
        HttpsURLConnection c=null;
        try{
            byte[] body=request.toString().getBytes(StandardCharsets.UTF_8);if(body.length>5*1024*1024)throw new LabJobs.Failure("请求内容超过限制");
            c=connection("responses","application/json");report.put("status","requesting");c.setFixedLengthStreamingMode(body.length);
            try(OutputStream out=c.getOutputStream()){for(int p=0;p<body.length;p+=16384){control.check();out.write(body,p,Math.min(16384,body.length-p));}}
            JSONObject result=read(c);report.put("status",safeField(result.optString("status","unknown")));
            JSONObject usage=result.optJSONObject("usage");if(usage!=null)report.put("usage",safeUsage(usage));
            JSONObject incomplete=result.optJSONObject("incomplete_details");if(incomplete!=null)report.put("incompleteReason",safeField(incomplete.optString("reason","")));
            return outputText(result);
        }catch(Exception e){String status=report.optString("status","");if("starting".equals(status)||"requesting".equals(status)||"completed".equals(status))report.put("status",control.cancelled?"cancelled":e instanceof LabJobs.Failure?"failed":e instanceof java.io.IOException?"network_error":"failed");throw e;}
        finally{report.put("elapsedMs",Math.max(0,(System.nanoTime()-started)/1000000));if(c!=null){control.detach(c);c.disconnect();}}
    }
    private void failReport(Exception error)throws Exception{
        String status=report.optString("status","");
        if("starting".equals(status)||"requesting".equals(status)||"completed".equals(status))
            report.put("status",control.cancelled?"cancelled":error instanceof LabJobs.Failure?"failed":error instanceof IOException?"network_error":"failed");
    }
    private static JSONObject safeUsage(JSONObject source)throws Exception{
        JSONObject result=new JSONObject();for(String key:new String[]{"input_tokens","output_tokens","total_tokens"}){Object v=source.opt(key);if(v instanceof Number&&((Number)v).longValue()>=0)result.put(key,((Number)v).longValue());}
        for(String name:new String[]{"input_tokens_details","output_tokens_details"}){JSONObject nested=source.optJSONObject(name);if(nested==null)continue;JSONObject copy=new JSONObject();for(String key:new String[]{"cached_tokens","reasoning_tokens"}){Object v=nested.opt(key);if(v instanceof Number&&((Number)v).longValue()>=0)copy.put(key,((Number)v).longValue());}result.put(name,copy);}return result;
    }
    private static String safeField(String value){return value!=null&&value.length()<=160&&value.matches("[a-zA-Z0-9_./:-]*")?value:"";}
    static String outputText(JSONObject response)throws Exception{
        if(!"completed".equals(response.optString("status",""))){JSONObject details=response.optJSONObject("incomplete_details");if(details!=null&&"max_output_tokens".equals(details.optString("reason","")))throw new LabJobs.Failure("OpenAI 输出预算已耗尽（包含推理 token），请调整输出预算后手动重试；原内容会保留");throw new LabJobs.Failure("OpenAI 未完成响应，请重试；已完成字幕会保留");}
        JSONArray output=response.optJSONArray("output");StringBuilder text=new StringBuilder();
        if(output!=null)for(int i=0;i<output.length();i++){
            JSONObject item=output.getJSONObject(i);if(!"message".equals(item.optString("type"))||!"assistant".equals(item.optString("role","assistant")))continue;
            JSONArray content=item.optJSONArray("content");if(content==null)continue;
            for(int n=0;n<content.length();n++){JSONObject part=content.getJSONObject(n);String type=part.optString("type");if("refusal".equals(type))throw new LabJobs.Failure("OpenAI 拒绝了这次请求；已完成字幕会保留");if("output_text".equals(type)){if(text.length()>0)text.append('\n');text.append(part.getString("text"));}}
        }
        if(text.length()==0||text.length()>100000)throw new LabJobs.Failure("OpenAI 返回了空内容或内容超过限制");return text.toString();
    }
    private JSONObject read(HttpsURLConnection c)throws Exception{
        control.check();int code=c.getResponseCode();boolean success=code>=200&&code<300;
        report.put("requestId",safeField(c.getHeaderField("x-request-id")));
        if(!success){
            report.put("status","http_error").put("httpStatus",code);
            try(InputStream stream=c.getErrorStream()){
                if(stream!=null){JSONObject error=readJson(stream).optJSONObject("error");if(error!=null){report.put("errorCode",safeField(error.optString("code","")));report.put("errorParam",safeField(error.optString("param","")));}}
            }catch(Exception ignored){}
            if(code==401||code==403)throw new LabJobs.Failure("OpenAI 密钥无效或没有此模型的访问权限");
            if(code==429)throw new LabJobs.Failure("OpenAI 额度不足或请求频繁，请稍后手动重试");
            if(code==400||code==404)throw new LabJobs.Failure("OpenAI 请求参数或模型能力不兼容，请检查模型、推理与采样参数；不会自动删参重试");
            throw new LabJobs.Failure("OpenAI 请求失败（HTTP "+code+"），请手动重试");
        }
        try(InputStream in=c.getInputStream()){return readJson(in);}
    }
    private JSONObject readJson(InputStream in)throws Exception{
        try(ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1){control.check();if(out.size()+n>2*1024*1024)throw new LabJobs.Failure("OpenAI 响应超过限制");out.write(b,0,n);}return new JSONObject(out.toString("UTF-8"));}
    }
    private static String limit(String value,int max){if(value==null)return "";return value.length()<=max?value:value.substring(0,max);}
}
