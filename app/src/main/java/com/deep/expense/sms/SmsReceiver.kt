package com.deep.expense.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.deep.expense.Store
import com.deep.expense.core.model.Source
import com.deep.expense.data.IncomingMsg
import com.deep.expense.notify.Notifier
import kotlinx.coroutines.launch

/** A3: live capture. Multi-part messages are joined per sender. The reconcile sweep (A4) catches anything missed. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        val sub = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))
        val msgs = parts.groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }.map { (addr, ps) ->
            IncomingMsg(addr, ps.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }, ps.first().timestampMillis, sub, Source.SMS)
        }
        val pending = goAsync()
        Store.scope.launch {
            try {
                val r = Store.repo.ingest(msgs)
                Notifier.afterIngest(context, r.newTxnIds)
                runCatching { com.deep.expense.loc.Locator.tag(context, r.newTxnIds) }
            } finally { pending.finish() }
        }
    }
}
