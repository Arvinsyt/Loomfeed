package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.feed.XmlPullParserFactory
import org.kxml2.io.KXmlParser
import org.xmlpull.v1.XmlPullParser

class KxmlPullParserFactory : XmlPullParserFactory {
    override fun create(): XmlPullParser = KXmlParser()
}
