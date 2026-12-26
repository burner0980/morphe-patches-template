package app.morphe.patches.qobuz.dj

internal const val DJ_ICON = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background>
        <shape><solid android:color="#FF101014"/></shape>
    </background>
    <foreground>
        <inset android:drawable="@drawable/ic_device_speaker" android:inset="30%"/>
    </foreground>
</adaptive-icon>
"""

internal const val DJ_ICON_OLD = """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item><shape android:shape="oval"><solid android:color="#FF101014"/></shape></item>
    <item android:drawable="@drawable/ic_device_speaker" android:top="10dp" android:bottom="10dp"
        android:left="10dp" android:right="10dp"/>
</layer-list>
"""
