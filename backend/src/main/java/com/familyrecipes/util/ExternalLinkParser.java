package com.familyrecipes.util;

import lombok.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 外部链接解析工具类
 * 用于解析各种平台的分享链接，提取URL、标题和来源
 */
public class ExternalLinkParser {
    
    private static final Logger log = LoggerFactory.getLogger(ExternalLinkParser.class);
    
    /**
     * 解析结果
     */
    @Data
    public static class ParseResult {
        private String url;           // 完整的URL
        private String title;         // 标题（从分享文本中提取）
        private String source;        // 来源平台
        private String rawText;       // 原始文本
    }
    
    // 各平台URL模式
    private static final Pattern XIAOHONGSHU_PATTERN = Pattern.compile("(https?://)?xhslink\\.com/[a-zA-Z0-9/]+");
    private static final Pattern XIACHUFANG_PATTERN = Pattern.compile("(https?://)?(?:www\\.)?xiachufang\\.com/recipe/\\d+/?");
    private static final Pattern DOUYIN_PATTERN = Pattern.compile("(https?://)?v\\.douyin\\.com/[a-zA-Z0-9]+/?");
    private static final Pattern BILIBILI_PATTERN = Pattern.compile("(https?://)?b23\\.tv/[a-zA-Z0-9]+");
    private static final Pattern BILIBILI_FULL_PATTERN = Pattern.compile("(https?://)?(?:www\\.)?bilibili\\.com/video/[a-zA-Z0-9]+");
    private static final Pattern MEISHIJIE_PATTERN = Pattern.compile("(https?://)?(?:www\\.)?meishij\\.net/");
    private static final Pattern DOUGUO_PATTERN = Pattern.compile("(https?://)?(?:www\\.)?douguo\\.com/");
    
    /**
     * 解析粘贴的链接内容
     * 
     * @param pastedText 用户粘贴的完整文本内容
     * @return 解析结果
     */
    public static ParseResult parse(String pastedText) {
        if (pastedText == null || pastedText.trim().isEmpty()) {
            return null;
        }
        
        pastedText = pastedText.trim();
        ParseResult result = new ParseResult();
        result.setRawText(pastedText);
        
        log.info("开始解析外部链接，原始文本长度: {}", pastedText.length());
        
        // 1. 提取URL
        String url = extractUrl(pastedText);
        if (url == null) {
            log.warn("无法从文本中提取有效URL");
            return null;
        }
        result.setUrl(url);
        log.info("提取到URL: {}", url);
        
        // 2. 识别来源平台
        String source = identifySource(url, pastedText);
        result.setSource(source);
        log.info("识别平台来源: {}", source);
        
        // 3. 提取标题
        String title = extractTitle(pastedText, source);
        result.setTitle(title);
        log.info("提取标题: {}", title);
        
        return result;
    }
    
    /**
     * 从文本中提取URL
     */
    private static String extractUrl(String text) {
        Matcher fullUrl = Pattern.compile("https?://[^\\s<>\"，。！？；（）]+").matcher(text);
        if (fullUrl.find()) return ensureHttps(fullUrl.group().replaceAll("[.,!;:）)]+$", ""));
        // 按行分割，逐行查找URL
        String[] lines = text.split("\\n");
        
        for (String line : lines) {
            line = line.trim();
            
            // 尝试各种平台的URL模式
            Matcher matcher;
            
            // 小红书短链接
            matcher = XIAOHONGSHU_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // 下厨房
            matcher = XIACHUFANG_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // 抖音短链接
            matcher = DOUYIN_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // B站短链接
            matcher = BILIBILI_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // B站完整链接
            matcher = BILIBILI_FULL_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // 美食杰
            matcher = MEISHIJIE_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // 豆果美食
            matcher = DOUGUO_PATTERN.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                return ensureHttps(url);
            }
            
            // 通用URL提取（包含http/https的）
            Pattern genericPattern = Pattern.compile("https?://[^\\s]+");
            matcher = genericPattern.matcher(line);
            if (matcher.find()) {
                String url = matcher.group();
                // 清理可能的尾部标点符号
                url = url.replaceAll("[。，！？、；：）)]+$", "");
                return url;
            }
        }
        
        return null;
    }
    
    /**
     * 识别平台来源
     */
    public static String sourceForUrl(String url) {
        String host;
        try {
            java.net.URI uri = java.net.URI.create(url.trim());
            if (!java.util.List.of("https", "http").contains(uri.getScheme()==null?"":uri.getScheme().toLowerCase(java.util.Locale.ROOT)) || uri.getUserInfo()!=null) return "网络";
            host = uri.getHost();
            if (host == null) return "网络";
            host = host.toLowerCase(java.util.Locale.ROOT);
            if(host.endsWith(".")) host=host.substring(0,host.length()-1);
        } catch (Exception e) { return "网络"; }
        String[][] platforms = {
            {"微信视频号","channels.weixin.qq.com","finder.video.qq.com"},
            {"微信公众号","mp.weixin.qq.com"},
            {"微信","weixin.qq.com"},
            {"抖音","douyin.com","iesdouyin.com"},
            {"TikTok","tiktok.com"},
            {"小红书","xiaohongshu.com","xhslink.com","xhslink.cn"},
            {"下厨房","xiachufang.com"},
            {"YouTube","youtube.com","youtu.be","youtube-nocookie.com"},
            {"Instagram","instagram.com","instagr.am"},
            {"Facebook","facebook.com","fb.watch","fb.com"},
            {"哔哩哔哩","bilibili.com","b23.tv"},
            {"美食杰","meishij.net"}, {"豆果美食","douguo.com"},
            {"美团","meituan.com","meituan.net"},
            {"大众点评","dianping.com","dpurl.cn"},
            {"饿了么","ele.me"},
            {"淘宝","taobao.com","tb.cn"},
            {"天猫","tmall.com"},
            {"京东","jd.com","3.cn"},
            {"拼多多","pinduoduo.com","yangkeduo.com"},
            {"高德地图","amap.com"},
            {"盒马","freshhema.com"},
            {"山姆","samsclub.cn"},
            {"Uber Eats","ubereats.com"},
            {"DoorDash","doordash.com"},
            {"Yelp","yelp.com"}
        };
        for (String[] platform : platforms) for (int i=1;i<platform.length;i++)
            if (host.equals(platform[i]) || host.endsWith("."+platform[i])) return platform[0];
        return "网络";
    }

    private static String identifySource(String url, String text) {
        return sourceForUrl(url);
    }

    /**
     * 从文本中提取标题
     */
    private static String extractTitle(String text, String source) {
        // 按行分割
        String[] lines = text.split("\\n");
        
        // 小红书：第一行通常是标题
        if ("小红书".equals(source)) {
            for (String line : lines) {
                line = line.trim();
                if (!line.isEmpty() && !line.startsWith("http") && !line.contains("复制") && !line.contains("打开")) {
                    // 清理特殊字符
                    line = line.replaceAll("【小红书】", "");
                    line = line.replaceAll("复制后打开.*", "");
                    if (!line.isEmpty()) {
                        return line;
                    }
                }
            }
        }
        
        // 抖音：查看【xxx的作品】
        if ("抖音".equals(source)) {
            Pattern pattern = Pattern.compile("【(.+?)的作品】(.+?)(?:https?://|$)", Pattern.DOTALL);
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                String title = matcher.group(2).trim();
                title = title.replaceAll("\\.\\.\\.$", "");
                title = title.replaceAll("[\\r\\n]+", " ");
                if (!title.isEmpty()) {
                    return title;
                }
            }
            
            // 备选：提取包含"作品"的行
            for (String line : lines) {
                if (line.contains("作品】") && !line.startsWith("http")) {
                    String title = line.replaceAll(".*作品】", "").trim();
                    title = title.replaceAll("https?://.*", "").trim();
                    title = title.replaceAll("\\.\\.\\.$", "").trim();
                    if (!title.isEmpty()) {
                        return title;
                    }
                }
            }
        }
        
        // 哔哩哔哩：查找【xxx】格式
        if ("哔哩哔哩".equals(source)) {
            Pattern pattern = Pattern.compile("【([^】]+)-哔哩哔哩】");
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                return matcher.group(1).trim();
            }
        }
        
        // 下厨房：通常是一个简单的链接，标题在网页上
        if ("下厨房".equals(source)) {
            // 第一行如果不是URL，可能是标题
            if (lines.length > 0) {
                String firstLine = lines[0].trim();
                if (!firstLine.startsWith("http") && firstLine.length() < 100) {
                    return firstLine;
                }
            }
        }
        
        // 通用提取：找第一行有意义的文本
        for (String line : lines) {
            line = line.trim();
            // 跳过URL行、复制提示行、过短的行
            if (line.isEmpty() || 
                line.startsWith("http") || 
                line.contains("复制") || 
                line.contains("打开") ||
                line.matches("^[0-9.:\\s]+$") ||  // 纯数字时间
                line.length() < 3) {
                continue;
            }
            
            // 清理特殊标记
            line = line.replaceAll("【[^】]+】", "");
            line = line.trim();
            
            if (!line.isEmpty() && line.length() >= 3) {
                // 限制标题长度
                if (line.length() > 100) {
                    line = line.substring(0, 97) + "...";
                }
                return line;
            }
        }
        
        // 如果没有提取到标题，使用默认值
        return source + "菜谱";
    }
    
    /**
     * 确保URL带有https://前缀
     */
    private static String ensureHttps(String url) {
        if (url == null) {
            return null;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            return "https://" + url;
        }
        // 将http升级为https
        if (url.startsWith("http://")) {
            return "https://" + url.substring(7);
        }
        return url;
    }
}

