package com.arvinsyt.loomfeed.di

import android.util.Xml
import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import org.xmlpull.v1.XmlPullParser

class AndroidXmlPullParserFactory : XmlPullParserFactory {
    override fun create(): XmlPullParser = Xml.newPullParser()
}
