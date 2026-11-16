"""Removing crash reporting must leave TikTok's native crash handler untouched."""
import pathlib
import shutil
import unittest
from test_author_network_runtime import run_java

ROOT = pathlib.Path(__file__).resolve().parents[1]
STUBS = {
    'android/content/Context.java': r'''package android.content;
import java.io.File;import java.util.*;
public class Context {
 public final Prefs prefs=new Prefs();private File files;
 public Context(){}public Context(File dir){files=dir;}
 public File getFilesDir(){return files;}
 public Prefs getSharedPreferences(String name,int mode){return prefs;}
 public static class Prefs {
  public final Map<String,Boolean> values=new HashMap<>();
  public Prefs edit(){return this;}
  public Prefs putBoolean(String k,boolean v){values.put(k,v);return this;}
  public boolean getBoolean(String k,boolean v){return values.containsKey(k)?values.get(k):v;}
  public void apply(){}
 }
}''',
    'mi/tiktokmi/Margy.java': 'package mi.tiktokmi;class Margy{static final String PREFS="settings";}',
}

def report_sources():
    sources=dict(STUBS)
    sources['mi/tiktokmi/CrashReports.java']=(ROOT/'inject/java/mi/tiktokmi/CrashReports.java').read_text()
    return sources

@unittest.skipUnless(shutil.which('javac') and shutil.which('java'), 'JDK required')
class CrashHandlerTest(unittest.TestCase):
    def test_native_handler_is_never_replaced(self):
        sources=report_sources()
        sources['mi/tiktokmi/Test.java']=r'''package mi.tiktokmi;
public class Test {
 public static void main(String[] args){
  android.content.Context c=new android.content.Context(new java.io.File(args[0]));
  final int[] crashes={0};Thread.UncaughtExceptionHandler nativeHandler=(t,e)->crashes[0]++;
  Thread.setDefaultUncaughtExceptionHandler(nativeHandler);
  CrashReports.start(c);CrashReports.start(c);
  if(Thread.getDefaultUncaughtExceptionHandler()!=nativeHandler)throw new AssertionError("native handler replaced");
  nativeHandler.uncaughtException(Thread.currentThread(),new RuntimeException("test"));
  if(crashes[0]!=1)throw new AssertionError("native crash path lost");
 }
}'''
        run_java(self,sources)
