package local.signalmonitor.probe;
import android.content.Context;
import android.net.*;
import android.os.Looper;
import android.telephony.*;
import java.io.*;
import java.util.concurrent.*;

public class Probe extends android.app.Service {
  public android.os.IBinder onBind(android.content.Intent i){return null;}
  public int onStartCommand(android.content.Intent intent,int flags,int id){
    android.app.NotificationManager nm=getSystemService(android.app.NotificationManager.class);
    nm.createNotificationChannel(new android.app.NotificationChannel("test","Network tests",2));
    startForeground(9,new android.app.Notification.Builder(this,"test").setContentTitle("Signal Monitor · Network test").setSmallIcon(android.R.drawable.stat_sys_download).build());
    new Thread(()->{
      String output;
      try {output=runTest(intent);}
      catch(Exception e){output="Error: "+e.toString();}
      try(FileOutputStream f=openFileOutput("result",MODE_PRIVATE)){f.write((intent.getStringExtra("job")+" "+output).getBytes());}
      catch(Exception ignored){}
      stopSelf(id);
    }).start();
    return START_NOT_STICKY;
  }
  String runTest(android.content.Intent intent) throws Exception {
    ConnectivityManager cm=getSystemService(ConnectivityManager.class);
    int slot=intent.getIntExtra("slot",-1);
    if(slot==-2){
      Network current=cm.getActiveNetwork();
      if(current==null)throw new IOException("Offline");
      String output=speed(null);
      if(!current.equals(cm.getActiveNetwork())) throw new IOException("Route unverified");
      return output;
    }
    int sub=slot<0?-1:SubscriptionManager.getSubscriptionId(slot);
    NetworkRequest.Builder builder = new NetworkRequest.Builder()
      .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
      .addTransportType(slot<0 ? NetworkCapabilities.TRANSPORT_WIFI : NetworkCapabilities.TRANSPORT_CELLULAR);
    if(slot>=0){
      if(sub<0) throw new IOException("Missing SIM");
      builder.setNetworkSpecifier(new TelephonyNetworkSpecifier.Builder().setSubscriptionId(sub).build());
    }
    ArrayBlockingQueue<Network> networks = new ArrayBlockingQueue<>(1);
    ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback(){
      public void onAvailable(Network net){ networks.offer(net); }
    };
    cm.requestNetwork(builder.build(),callback,14000);
    try {
      Network net=networks.poll(15,TimeUnit.SECONDS);
      if(net==null) throw new IOException("Selected network unavailable");
      NetworkCapabilities caps=cm.getNetworkCapabilities(net);
      if(caps==null || !caps.hasTransport(slot<0?1:0) || caps.hasTransport(4)
         || (slot>=0 && !caps.getSubscriptionIds().contains(sub))) throw new IOException("Route unverified");
      return intent.getBooleanExtra("measure",false)?speed(net):"verified";
    } finally { cm.unregisterNetworkCallback(callback); }
  }
  static String speed(Network net) throws Exception {
    long[] ms=new long[3], timings=new long[5];
    for(int step=0;step<7;step++){
      int i=Math.max(0,step-4);
      int size=i==0?0:i==1?4000000:1000000;
      java.net.URL url=
        new java.net.URL("https://speed.cloudflare.com/"+(i==2?"__up":"__down?bytes="+size));
      java.net.HttpURLConnection c=(java.net.HttpURLConnection)(net==null?url.openConnection():net.openConnection(url,java.net.Proxy.NO_PROXY));
      c.setConnectTimeout(6000); c.setReadTimeout(9000); c.setUseCaches(false);
      c.setInstanceFollowRedirects(false); c.setRequestProperty("Accept-Encoding","identity");
      long start=System.nanoTime();
      try{
        if(i==2){
          c.setDoOutput(true); c.setFixedLengthStreamingMode(size);
          try(OutputStream out=c.getOutputStream()){out.write(new byte[size]);}
        }
        if(c.getResponseCode()/100!=2)throw new IOException("Endpoint unavailable");
        int count=0,k;
        try(InputStream in=c.getInputStream()){
          byte[] buf=new byte[32768];
          while((k=in.read(buf))!=-1)count+=k;
        }
        if(i==1 && count!=size)throw new IOException("Incomplete download");
        ms[i]=Math.max(1,(System.nanoTime()-start)/1000000);
        if(i==0)timings[step]=ms[i];
      } finally { c.disconnect(); }
    }
    long variation=0;
    for(int i=1;i<5;i++)variation+=Math.abs(timings[i]-timings[i-1]);
    java.util.Arrays.sort(timings);
    return timings[2]+" "+ms[1]+" "+ms[2]+" "+Math.round(variation/4.0);
  }
}
