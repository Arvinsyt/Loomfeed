package com.arvinsyt.loomfeed.core.feed

import org.xmlpull.v1.XmlPullParser

fun interface XmlPullParserFactory {
    fun create(): XmlPullParser
}
