package local.signalmonitor.probe;

import android.content.*;
import android.database.*;
import android.net.*;
import android.telephony.SubscriptionManager;
import static android.net.NetworkCapabilities.*;

// Read-only, DUMP-protected status for the local ADB dashboard.
public class RouteProvider extends ContentProvider {
  public boolean onCreate(){ return true; }
  public Cursor query(Uri uri,String[] projection,String selection,String[] args,String order) {
    ConnectivityManager cm=getContext().getSystemService(ConnectivityManager.class);
    Network n=cm.getActiveNetwork();
    NetworkCapabilities caps=cm.getNetworkCapabilities(n);
    String path=n==null?"Offline":caps==null?"Unknown":
      caps.hasTransport(TRANSPORT_VPN)?"VPN":caps.hasTransport(TRANSPORT_WIFI)?"Wi-Fi":
      caps.hasTransport(TRANSPORT_CELLULAR)?"Mobile":"Other";
    String vpn=caps==null?"Unknown":caps.hasTransport(TRANSPORT_VPN)?"On":
      caps.hasCapability(NET_CAPABILITY_NOT_VPN)?"Off":"Unknown";
    String access=caps==null?"Unknown":caps.hasCapability(NET_CAPABILITY_CAPTIVE_PORTAL)?"Portal":
      caps.hasCapability(NET_CAPABILITY_VALIDATED)?"Validated":"Unverified";
    int slot=-1;
    try {
      int id=SubscriptionManager.getActiveDataSubscriptionId();
      if(SubscriptionManager.isValidSubscriptionId(id))slot=SubscriptionManager.getSlotIndex(id);
    } catch(RuntimeException ignored){}
    MatrixCursor rows=new MatrixCursor(new String[]{"route","vpn","access","slot"});
    rows.addRow(new Object[]{path,vpn,access,slot});
    return rows;
  }
  public String getType(Uri uri){return null;}
  public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
  public int update(Uri uri,ContentValues values,String where,String[] args){throw new UnsupportedOperationException();}
  public int delete(Uri uri,String where,String[] args){throw new UnsupportedOperationException();}
}
