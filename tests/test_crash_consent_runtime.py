"""The tutorial no longer waits for an upload opt-in dialog."""
import shutil
import unittest
from test_author_network_runtime import run_java
from test_crash_handler_runtime import ROOT, STUBS

@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class CrashConsentRuntimeTest(unittest.TestCase):
    def test_no_dialog_or_preferences_are_needed(self):
        sources=dict(STUBS)
        sources['android/app/Activity.java']='package android.app;public class Activity extends android.content.Context{}'
        sources['mi/tiktokmi/CrashConsent.java']=(ROOT/'inject/java/mi/tiktokmi/CrashConsent.java').read_text()
        sources['mi/tiktokmi/Test.java']=r'''package mi.tiktokmi;
public class Test {
 public static void main(String[] args){
  android.app.Activity a=new android.app.Activity();final int[] next={0};
  if(!CrashConsent.asked(a))throw new AssertionError("tutorial blocked by crash consent");
  CrashConsent.show(a,()->next[0]++);CrashConsent.paused(a);
  if(next[0]!=1||!a.prefs.values.isEmpty())throw new AssertionError("unexpected consent side effect");
 }
}'''
        run_java(self,sources)
