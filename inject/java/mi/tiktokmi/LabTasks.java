package mi.tiktokmi;

import android.app.Activity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** A live, account-scoped view of explicitly requested work. */
final class LabTasks {
    private final Activity activity;
    private final String scope;
    private final Lab.Guard active;
    private final Consumer<LabRecord> open;
    private final LinearLayout content;
    private final TextView counts,empty;
    private final Map<Long,Row> rows=new LinkedHashMap<>();

    LabTasks(Activity activity,LinearLayout parent,String scope,Lab.Guard active,Consumer<LabRecord> open){
        this.activity=activity;this.scope=scope;this.active=active;this.open=open;
        ScrollView scroll=new ScrollView(activity);
        content=LabUi.column(activity);int pad=LabUi.dp(activity,16);content.setPadding(pad,pad,pad,pad);
        scroll.addView(content);parent.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        counts=LabUi.text(activity,"",14,LabUi.INK);content.addView(counts);
        TextView hint=LabUi.text(activity,"切换视频或关闭小窗后，已开始的任务会继续。",12,LabUi.MUTED);
        hint.setPadding(0,pad/2,0,pad);content.addView(hint);
        empty=LabUi.text(activity,"暂无任务。回到视频后可生成字幕或总结。",14,LabUi.MUTED);content.addView(empty);
        render();
    }

    private boolean valid(){return active.active()&&scope.equals(LabPlayback.scope())&&!activity.isFinishing()&&!activity.isDestroyed();}
    void render(){
        if(!valid())return;
        List<LabJobs.Task> tasks=LabJobs.tasks(scope);Set<Long> present=new HashSet<>();
        counts.setText(LabJobs.activity(scope));empty.setVisibility(tasks.isEmpty()?View.VISIBLE:View.GONE);
        for(LabJobs.Task task:tasks){
            present.add(task.ticket);Row row=rows.get(task.ticket);
            if(row==null){row=new Row();rows.put(task.ticket,row);content.addView(row.view);}
            row.bind(task);
        }
        Iterator<Map.Entry<Long,Row>> iterator=rows.entrySet().iterator();
        while(iterator.hasNext()){Map.Entry<Long,Row> entry=iterator.next();if(!present.contains(entry.getKey())){content.removeView(entry.getValue().view);iterator.remove();}}
    }

    private final class Row {
        final LinearLayout view=LabUi.column(activity);
        final TextView title=LabUi.text(activity,"",14,LabUi.INK),status=LabUi.text(activity,"",12,LabUi.MUTED);
        final ImageButton cancel;
        LabJobs.Task task;
        Row(){
            int pad=LabUi.dp(activity,10);view.setPadding(0,pad,0,pad);
            LinearLayout header=LabUi.row(activity);title.setMaxLines(2);header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            header.addView(LabUi.icon(activity,"article","查看视频资料",()->{if(valid()&&task!=null)open.accept(task.record());}));
            cancel=LabUi.icon(activity,"close","取消此任务",()->{if(valid()&&task!=null&&task.busy){LabJobs.cancel(task);render();}});header.addView(cancel);
            view.addView(header);view.addView(status);view.addView(LabUi.line(activity));
        }
        void bind(LabJobs.Task value){
            task=value;title.setText(value.title.isEmpty()?"视频 "+value.id:value.title);
            String detail=value.status;
            if(value.state==LabJobs.State.WAITING)detail=value.position>0?"等待中 · 第 "+value.position+" 项":"等待开始";
            else if(value.state==LabJobs.State.RUNNING)detail+=" · "+value.progress+"%";
            status.setText(kind(value.kind)+" · "+detail);cancel.setVisibility(value.busy?View.VISIBLE:View.GONE);
            cancel.setEnabled(value.state!=LabJobs.State.CANCELLING);
        }
    }
    private static String kind(String value){
        switch(value){
            case "subtitles":return "双语字幕";
            case "sentence_translation":return "整句翻译";
            case "visual":return "含画面总结";
            case "summary":return "字幕总结";
            case "question":return "追问";
            default:return "离线保存";
        }
    }
}
