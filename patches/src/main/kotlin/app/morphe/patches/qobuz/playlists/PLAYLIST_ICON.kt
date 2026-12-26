package app.morphe.patches.qobuz.playlists

internal const val PLAYLIST_ICON = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background>
        <shape><solid android:color="#FF101014"/></shape>
    </background>
    <foreground>
        <inset android:drawable="@drawable/ic_library_user_library" android:inset="30%"/>
    </foreground>
</adaptive-icon>
"""

internal const val PLAYLIST_ICON_OLD = """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item><shape android:shape="oval"><solid android:color="#FF101014"/></shape></item>
    <item android:drawable="@drawable/ic_library_user_library" android:top="10dp" android:bottom="10dp"
        android:left="10dp" android:right="10dp"/>
</layer-list>
"""
