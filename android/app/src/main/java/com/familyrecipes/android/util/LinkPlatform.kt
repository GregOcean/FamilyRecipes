package com.familyrecipes.android.util

/** Classify the URL host, never arbitrary share text, paths or redirect parameters. */
enum class LinkPlatform(val label:String, val mark:String, val background:Long, vararg val hosts:String) {
    XIAOHONGSHU("小红书","小红书",0xFFDF2846,"xiaohongshu.com","xhslink.com","xhslink.cn"),
    BILIBILI("bilibili","bilibili",0xFFCA4978,"bilibili.com","b23.tv"),
    YOUTUBE("YouTube","▶",0xFFCC2027,"youtube.com","youtu.be","youtube-nocookie.com"),
    DOUYIN("抖音","抖音",0xFF242331,"douyin.com","iesdouyin.com"),
    TIKTOK("TikTok","♪",0xFF242331,"tiktok.com"),
    CHANNELS("微信视频号","视频号",0xFFD57620,"channels.weixin.qq.com","finder.video.qq.com"),
    WECHAT("微信","微信",0xFF278643,"mp.weixin.qq.com","weixin.qq.com"),
    XIACHUFANG("下厨房","下厨房",0xFFB64C32,"xiachufang.com"),
    INSTAGRAM("Instagram","IG",0xFFAD367B,"instagram.com","instagr.am"),
    FACEBOOK("Facebook","f",0xFF2563B7,"facebook.com","fb.watch","fb.com"),
    DOUGUO("豆果美食","豆果",0xFF63813B,"douguo.com"),
    MEISHIJIE("美食杰","美食杰",0xFFB64C32,"meishij.net"),
    MEITUAN("美团","美团",0xFFE39E1A,"meituan.com","meituan.net"),
    DIANPING("大众点评","点评",0xFFE85C28,"dianping.com","dpurl.cn"),
    ELEME("饿了么","饿了么",0xFF1D8FE1,"ele.me"),
    TAOBAO("淘宝","淘宝",0xFFFF6A00,"taobao.com","tb.cn"),
    TMALL("天猫","天猫",0xFFE6162D,"tmall.com"),
    JD("京东","京东",0xFFE1251B,"jd.com","3.cn"),
    PDD("拼多多","拼多多",0xFFE02E24,"pinduoduo.com","yangkeduo.com"),
    HEMA("盒马","盒马",0xFF0077FF,"freshhema.com"),
    SAMS("山姆","山姆",0xFF0060A9,"samsclub.cn"),
    AMAP("高德地图","高德",0xFF1A73E8,"amap.com"),
    UBEREATS("Uber Eats","UE",0xFF1F7A4C,"ubereats.com"),
    DOORDASH("DoorDash","DD",0xFFD9381E,"doordash.com"),
    YELP("Yelp","Yelp",0xFFC72C28,"yelp.com"),
    WEB("Web","↗",0xFF70665D);

    companion object {
        fun fromUrl(value:String):LinkPlatform {
            val uri=runCatching { java.net.URI(value.trim()) }.getOrNull() ?: return WEB
            if(uri.scheme?.lowercase() !in listOf("http","https") || uri.userInfo!=null) return WEB
            val host=uri.host?.lowercase(java.util.Locale.ROOT)?.trimEnd('.') ?: return WEB
            return values().firstOrNull { platform -> platform.hosts.any { host==it || host.endsWith(".$it") } } ?: WEB
        }
    }
}
