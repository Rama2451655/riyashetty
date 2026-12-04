package com.rama.riya

import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: one tap from the notification shade opens the Notes screen. */
class NotesTile : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val t = qsTile ?: return
        t.state = Tile.STATE_ACTIVE
        t.label = "Notes"
        t.subtitle = Notes.all(this).size.toString() + " saved"
        t.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val i = Intent(this, NotesActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(
                android.app.PendingIntent.getActivity(this, 774, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            ) else { @Suppress("DEPRECATION") startActivityAndCollapse(i) }
        } catch (e: Exception) { }
    }
}
