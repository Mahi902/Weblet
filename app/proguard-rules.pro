# WorkManager instantiates RefreshWorker reflectively; keep its constructor.
-keep class com.mahi902.weblet.RefreshWorker { <init>(...); }
