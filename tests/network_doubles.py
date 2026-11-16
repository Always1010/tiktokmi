"""Compile the production network policy without Android or real sockets."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def with_network(sources):
    sources['mi/tiktokmi/Net.java'] = (ROOT / 'inject/java/mi/tiktokmi/Net.java').read_text()
    sources.setdefault('mi/tiktokmi/Diary.java', 'package mi.tiktokmi;class Diary{static void note(String s){}}')
    sources.setdefault('mi/tiktokmi/DownloadTasks.java', '''package mi.tiktokmi;
class DownloadTasks {static class Control {
 boolean stopped;long limit;java.net.HttpURLConnection connection;
 boolean cancelled(){return stopped;}
}}''')
    return sources
