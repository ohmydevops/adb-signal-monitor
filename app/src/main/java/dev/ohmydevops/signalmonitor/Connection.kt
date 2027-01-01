package dev.ohmydevops.signalmonitor

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.ConnectivityManager
import android.net.NetworkCapabilities.*
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

internal data class Connection(
    val path:String="Unknown", val vpn:String="Unknown", val access:String="Unknown",
    val sim:String="Unavailable", val subId:Int?=null, val metered:String="Unknown",
    val radio:Reading?=null
)

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
internal fun connection(c:Context):Connection {
    val cm=c.getSystemService(ConnectivityManager::class.java) ?: return Connection()
    val net=cm.activeNetwork
    val caps=cm.getNetworkCapabilities(net)
    val vpn=when {
        caps==null -> "Unknown"
        caps.hasTransport(TRANSPORT_VPN) -> "On"
        caps.hasCapability(NET_CAPABILITY_NOT_VPN) -> "Off"
        else -> "Unknown"
    }
    val access=when {
        net==null -> "Offline"
        caps==null -> "Unknown"
        caps.hasCapability(NET_CAPABILITY_CAPTIVE_PORTAL) -> "Sign-in required"
        caps.hasCapability(NET_CAPABILITY_VALIDATED) -> "Validated"
        else -> "Unverified"
    }
    val state=Connection(if(net==null) "Offline" else route(c,net),vpn,access,
        metered=when(caps?.hasCapability(NET_CAPABILITY_NOT_METERED)) {
            true -> "No"
            false -> "Yes"
            null -> "Unknown"
        })
    if(c.checkSelfPermission(READ_PHONE_STATE)!=PERMISSION_GRANTED) return state
    return runCatching {
        val manager=c.getSystemService(SubscriptionManager::class.java) ?: return state
        val id=if(Build.VERSION.SDK_INT>=30) SubscriptionManager.getActiveDataSubscriptionId()
               else SubscriptionManager.getDefaultDataSubscriptionId()
        if(id<0) return state
        val sub=manager.getActiveSubscriptionInfo(id) ?: return state
        val slot=sub.simSlotIndex+1
        if(slot<1) return state
        val radio=runCatching { radios(c).singleOrNull { it.slot==slot } }.getOrNull()
        val name=radio?.name ?: sub.carrierName?.toString().orEmpty()
        state.copy(sim="SIM $slot · $name",subId=id,radio=radio)
    }.getOrDefault(state)
}

@Suppress("DEPRECATION")
internal fun readNumber(c:Context,id:Int):String? {
    if(c.checkSelfPermission(READ_PHONE_NUMBERS)!=PERMISSION_GRANTED) return null
    return runCatching {
        if(Build.VERSION.SDK_INT>=33) c.getSystemService(SubscriptionManager::class.java)?.getPhoneNumber(id)
        else c.getSystemService(TelephonyManager::class.java)?.createForSubscriptionId(id)?.line1Number
    }.getOrNull()?.takeIf { it.isNotBlank() }
}
