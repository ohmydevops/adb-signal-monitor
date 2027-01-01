package dev.ohmydevops.signalmonitor

import android.os.Build
import android.telephony.*

// The subscription token is used only in memory to reject SIM swaps.
data class ServingCell(val subscription:Int,val identity:String)

internal fun cellKey(radio:String,mcc:String?,mnc:String?,id:Long,area:Int?=null):String? {
    if(mcc==null || mnc==null || mcc.length!=3 || mnc.length !in 2..3 ||
        !mcc.all { it.isDigit() } || !mnc.all { it.isDigit() }) return null
    val max=when(radio) {
        "NR" -> 0xfffffffffL
        "LTE","WCDMA","TD" -> 0xfffffffL
        "GSM" -> 65535L
        else -> return null
    }
    if(id !in 0L..max) return null
    if(radio=="GSM" && (area==null || area !in 0..65535)) return null
    return "$radio $mcc-$mnc / "+(area?.let { "$it-" } ?: "")+id
}

@Suppress("DEPRECATION")
internal fun registeredCell(state:ServiceState?,subscription:Int):ServingCell? {
    if(Build.VERSION.SDK_INT<30 || state==null) return null
    val entry=state.networkRegistrationInfoList.singleOrNull {
        it.transportType==AccessNetworkConstants.TRANSPORT_TYPE_WWAN &&
            it.domain and NetworkRegistrationInfo.DOMAIN_PS!=0 &&
            (if(Build.VERSION.SDK_INT>=34) it.isNetworkRegistered else it.isRegistered)
    } ?: return null
    val key=when(val cell=entry.cellIdentity) {
        is CellIdentityLte -> cellKey("LTE",cell.mccString,cell.mncString,cell.ci.toLong())
        is CellIdentityNr -> cellKey("NR",cell.mccString,cell.mncString,cell.nci)
        is CellIdentityWcdma -> cellKey("WCDMA",cell.mccString,cell.mncString,cell.cid.toLong())
        is CellIdentityTdscdma -> cellKey("TD",cell.mccString,cell.mncString,cell.cid.toLong())
        is CellIdentityGsm -> cellKey("GSM",cell.mccString,cell.mncString,cell.cid.toLong(),cell.lac)
        else -> null
    } ?: return null
    return ServingCell(subscription,key)
}

internal fun previousCell(before:ServingCell?,current:ServingCell?):String? =
    before?.takeIf { current!=null && current.subscription==it.subscription &&
        current.identity!=it.identity }?.identity
