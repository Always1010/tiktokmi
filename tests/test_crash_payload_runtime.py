"""Legacy opt-in cannot re-enable uploads or preserve queued crash payloads."""
import shutil
import unittest
from test_author_network_runtime import run_java
from test_crash_handler_runtime import report_sources

@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class CrashPayloadTest(unittest.TestCase):
    def test_old_opt_in_and_pending_reports_are_retired(self):
        sources=report_sources()
        sources['mi/tiktokmi/Test.java']=r'''package mi.tiktokmi;
import java.io.*;
public class Test {
 public static void main(String[] args)throws Exception {
  File root=new File(args[0]),queue=new File(root,"tiktokmi-crashes");queue.mkdir();
  File report=new File(queue,"old.json");try(FileWriter w=new FileWriter(report)){w.write("private legacy report");}
  android.content.Context c=new android.content.Context(root);
  c.prefs.putBoolean("crash_reports",true);
  CrashReports.start(c);
  if(report.exists()||CrashReports.enabled(c)||c.prefs.getBoolean("crash_reports",true))throw new AssertionError("legacy opt-in survived");
  CrashReports.set(c,true);CrashReports.save(new RuntimeException("private exception text"));CrashReports.flush();
  if(CrashReports.enabled(c)||queue.list().length!=0)throw new AssertionError("reporting could be re-enabled");
 }
}'''
        run_java(self,sources)
