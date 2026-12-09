use crate::privacy::PrivacyGuard;
use scraper::node::Node;
use scraper::{ElementRef, Html, Selector};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use url::Url;

const MAX_READER_HTML_BYTES: usize = 2 * 1024 * 1024;

/// Cleaned and extracted article representation for Kaspa Browser Reader Mode.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExtractedArticle {
    pub title: String,
    pub byline: Option<String>,
    pub lead_image: Option<String>,
    pub content_html: String,
    pub text_content: String,
    pub word_count: usize,
    pub reading_time_minutes: usize,
    pub has_video: bool,
    pub video_embeds: Vec<String>,
}

pub struct NativeReaderEngine;

impl NativeReaderEngine {
    /// Extracts clean article content, title, lead image, and allowlisted video embeds from raw HTML
    /// using an HTML DOM allowlist sanitizer.
    pub fn extract_article(raw_html: &str, base_url: Option<&str>) -> ExtractedArticle {
        let bounded_html = if raw_html.len() > MAX_READER_HTML_BYTES {
            let mut cut = MAX_READER_HTML_BYTES;
            while cut > 0 && !raw_html.is_char_boundary(cut) {
                cut -= 1;
            }
            &raw_html[..cut]
        } else {
            raw_html
        };

        if bounded_html.trim().is_empty() {
            return ExtractedArticle {
                title: "Reader View".to_string(),
                byline: None,
                lead_image: None,
                content_html: "<p>No content available.</p>".to_string(),
                text_content: "No content available.".to_string(),
                word_count: 0,
                reading_time_minutes: 1,
                has_video: false,
                video_embeds: Vec::new(),
            };
        }

        let base_parsed = base_url.and_then(|u| Url::parse(u.trim()).ok());
        let document = Html::parse_document(bounded_html);

        let title = Self::extract_title(&document);
        let byline = Self::extract_byline(&document);
        let lead_image = Self::extract_lead_image(&document, base_parsed.as_ref());

        let (content_html, text_content, video_embeds) =
            Self::extract_and_sanitize_dom(&document, base_parsed.as_ref());
        let has_video = !video_embeds.is_empty();

        let word_count = text_content
            .split_whitespace()
            .filter(|w| !w.is_empty())
            .count();
        let reading_time_minutes = std::cmp::max(1, (word_count + 199) / 200);

        ExtractedArticle {
            title,
            byline,
            lead_image,
            content_html,
            text_content,
            word_count,
            reading_time_minutes,
            has_video,
            video_embeds,
        }
    }

    /// Generates an isolated, escaped Reader Mode HTML document with CSP hardening.
    pub fn generate_reader_html(
        article: &ExtractedArticle,
        theme: &str,
        font_size_sp: i32,
    ) -> String {
        let safe_font_size = font_size_sp.clamp(10, 42);
        let (bg_color, text_color, accent_color, card_bg, border_color) =
            match theme.to_lowercase().as_str() {
                "sepia" => ("#FBF0D9", "#3D2E1E", "#9A3412", "#F3E5AB", "#E2D1A6"),
                "oled" => ("#000000", "#F1F5F9", "#38BDF8", "#121212", "#27272A"),
                "light" => ("#FFFFFF", "#0F172A", "#0284C7", "#F1F5F9", "#E2E8F0"),
                _ => ("#0F172A", "#E2E8F0", "#22D3EE", "#1E293B", "#334155"),
            };

        let escaped_title = html_escape(&article.title);

        let lead_img_tag = match article.lead_image.as_deref() {
            Some(img_url) if PrivacyGuard::is_public_http_url(img_url) => format!(
                r#"<img src="{}" class="lead-img" alt="Lead Image" />"#,
                html_escape(img_url)
            ),
            _ => String::new(),
        };

        let byline_tag = match article.byline.as_deref() {
            Some(author) if !author.trim().is_empty() => {
                format!(r#"<div class="byline">By {}</div>"#, html_escape(author))
            }
            _ => String::new(),
        };

        let meta_stats = format!(
            r#"<div class="meta-row"><span>{} min read</span> &bull; <span>{} words</span></div>"#,
            article.reading_time_minutes, article.word_count
        );

        format!(
            r#"<!DOCTYPE html>
<html>
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src https: http:; style-src 'unsafe-inline'; frame-src https://www.youtube.com https://youtube.com https://www.youtube-nocookie.com https://player.vimeo.com https://www.dailymotion.com;">
    <title>{}</title>
    <style>
        * {{ box-sizing: border-box; }}
        body {{
            font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;
            line-height: 1.75;
            font-size: {}px;
            color: {};
            background-color: {};
            padding: 24px 20px 80px 20px;
            max-width: 820px;
            margin: 0 auto;
            word-break: break-word;
        }}
        h1 {{
            color: {};
            font-size: 1.85em;
            line-height: 1.3;
            margin-bottom: 0.3em;
            font-weight: 700;
        }}
        .byline {{
            font-size: 0.9em;
            opacity: 0.85;
            margin-bottom: 0.4em;
            font-weight: 500;
        }}
        .meta-row {{
            font-size: 0.8em;
            opacity: 0.65;
            margin-bottom: 1.2em;
            padding-bottom: 0.8em;
            border-bottom: 1px solid {};
        }}
        .lead-img {{
            width: 100%;
            max-height: 420px;
            object-fit: cover;
            border-radius: 12px;
            margin: 1em 0;
            border: 1px solid {};
        }}
        img {{
            max-width: 100%;
            height: auto;
            border-radius: 8px;
            margin: 1.2em 0;
        }}
        p {{ margin-bottom: 1.35em; }}
        a {{ color: {}; text-decoration: underline; }}
        pre, code {{
            background: {};
            border: 1px solid {};
            padding: 12px;
            border-radius: 8px;
            overflow-x: auto;
            font-family: monospace;
            font-size: 0.9em;
        }}
        blockquote {{
            border-left: 4px solid {};
            margin: 1.5em 0;
            padding: 8px 16px;
            background: {};
            border-radius: 0 8px 8px 0;
            font-style: italic;
        }}
        .video-container {{
            position: relative;
            padding-bottom: 56.25%;
            height: 0;
            overflow: hidden;
            max-width: 100%;
            margin: 1.5em 0;
            border-radius: 12px;
            border: 1px solid {};
        }}
        .video-container iframe {{
            position: absolute;
            top: 0;
            left: 0;
            width: 100%;
            height: 100%;
            border: 0;
        }}
    </style>
</head>
<body>
    <h1>{}</h1>
    {}
    {}
    {}
    <div class="article-content">
        {}
    </div>
</body>
</html>"#,
            escaped_title,
            safe_font_size,
            text_color,
            bg_color,
            accent_color,
            border_color,
            border_color,
            accent_color,
            card_bg,
            border_color,
            accent_color,
            card_bg,
            border_color,
            escaped_title,
            byline_tag,
            meta_stats,
            lead_img_tag,
            article.content_html
        )
    }

    fn resolve_public_url(raw: &str, base: Option<&Url>) -> Option<String> {
        let trimmed = raw.trim();
        if trimmed.is_empty() {
            return None;
        }
        let resolved = if let Some(b) = base {
            b.join(trimmed).ok()?
        } else {
            Url::parse(trimmed).ok()?
        };
        let url_str = resolved.to_string();
        if PrivacyGuard::is_public_http_url(&url_str) {
            Some(url_str)
        } else {
            None
        }
    }

    fn is_allowed_video_embed_url(raw: &str, base: Option<&Url>) -> Option<String> {
        let resolved = Self::resolve_public_url(raw, base)?;
        let parsed = Url::parse(&resolved).ok()?;
        if parsed.scheme() != "https" {
            return None;
        }
        let host = parsed.host_str()?.to_ascii_lowercase();
        let allowed = host == "www.youtube.com"
            || host == "youtube.com"
            || host == "www.youtube-nocookie.com"
            || host == "youtube-nocookie.com"
            || host == "player.vimeo.com"
            || host == "www.dailymotion.com"
            || host == "dailymotion.com";
        if allowed {
            Some(resolved)
        } else {
            None
        }
    }

    fn extract_title(doc: &Html) -> String {
        if let Ok(og_selector) = Selector::parse(r#"meta[property="og:title"]"#) {
            if let Some(el) = doc.select(&og_selector).next() {
                if let Some(content) = el.value().attr("content") {
                    let trimmed = content.trim();
                    if !trimmed.is_empty() {
                        return trimmed.to_string();
                    }
                }
            }
        }

        if let Ok(h1_selector) = Selector::parse("h1") {
            if let Some(el) = doc.select(&h1_selector).next() {
                let text = el.text().collect::<Vec<_>>().join(" ").trim().to_string();
                if !text.is_empty() {
                    return text;
                }
            }
        }

        if let Ok(title_selector) = Selector::parse("title") {
            if let Some(el) = doc.select(&title_selector).next() {
                let text = el.text().collect::<Vec<_>>().join(" ").trim().to_string();
                if !text.is_empty() {
                    return text;
                }
            }
        }

        "Reader View".to_string()
    }

    fn extract_byline(doc: &Html) -> Option<String> {
        let author_selectors = [
            r#"meta[name="author"]"#,
            r#"meta[property="article:author"]"#,
            r#"[rel="author"]"#,
            r#".byline"#,
            r#".author"#,
            r#".post-author"#,
        ];

        for sel_str in author_selectors {
            if let Ok(sel) = Selector::parse(sel_str) {
                if let Some(el) = doc.select(&sel).next() {
                    if let Some(content) = el.value().attr("content") {
                        let trimmed = content.trim();
                        if !trimmed.is_empty() && trimmed.len() < 120 {
                            return Some(trimmed.to_string());
                        }
                    }
                    let text = el.text().collect::<Vec<_>>().join(" ").trim().to_string();
                    if !text.is_empty() && text.len() < 80 {
                        return Some(text);
                    }
                }
            }
        }
        None
    }

    fn extract_lead_image(doc: &Html, base: Option<&Url>) -> Option<String> {
        let img_selectors = [
            r#"meta[property="og:image"]"#,
            r#"meta[name="twitter:image"]"#,
            r#"article img"#,
            r#"main img"#,
        ];

        for sel_str in img_selectors {
            if let Ok(sel) = Selector::parse(sel_str) {
                if let Some(el) = doc.select(&sel).next() {
                    if let Some(content) = el.value().attr("content") {
                        if let Some(url) = Self::resolve_public_url(content, base) {
                            return Some(url);
                        }
                    }
                    if let Some(src) = el.value().attr("src") {
                        let lower = src.trim().to_ascii_lowercase();
                        if !lower.contains("icon") && !lower.contains("avatar") {
                            if let Some(url) = Self::resolve_public_url(src, base) {
                                return Some(url);
                            }
                        }
                    }
                }
            }
        }
        None
    }

    fn is_noise_container(el: ElementRef<'_>) -> bool {
        let tag = el.value().name().to_ascii_lowercase();
        if matches!(
            tag.as_str(),
            "script"
                | "style"
                | "noscript"
                | "nav"
                | "footer"
                | "header"
                | "aside"
                | "form"
                | "button"
                | "input"
                | "select"
                | "textarea"
                | "object"
                | "embed"
                | "svg"
                | "canvas"
                | "template"
        ) {
            return true;
        }

        const NOISE_TOKENS: &[&str] = &[
            "ad",
            "ads",
            "ad-banner",
            "advertisement",
            "banner",
            "social-share",
            "cookie-consent",
            "sidebar",
            "popup",
        ];

        for attr_name in ["class", "id"] {
            if let Some(val) = el.value().attr(attr_name) {
                for token in val
                    .split(|c: char| !c.is_ascii_alphanumeric() && c != '-' && c != '_')
                    .map(|t| t.to_ascii_lowercase())
                {
                    if NOISE_TOKENS.contains(&token.as_str()) {
                        return true;
                    }
                }
            }
        }
        false
    }

    fn serialize_sanitized_node(
        node: ego_tree::NodeRef<'_, Node>,
        base: Option<&Url>,
        out_html: &mut String,
        out_text: &mut String,
        video_embeds: &mut Vec<String>,
        seen_videos: &mut HashSet<String>,
    ) {
        match node.value() {
            Node::Text(t) => {
                let text = t.text.as_ref();
                out_html.push_str(&html_escape(text));
                out_text.push_str(text);
                out_text.push(' ');
            }
            Node::Element(el_data) => {
                let Some(el_ref) = ElementRef::wrap(node) else {
                    return;
                };
                if Self::is_noise_container(el_ref) {
                    return;
                }

                let tag = el_data.name().to_ascii_lowercase();
                if tag == "iframe" {
                    if let Some(src) = el_data.attr("src") {
                        if let Some(safe_src) = Self::is_allowed_video_embed_url(src, base) {
                            let iframe_html = format!(
                                r#"<iframe src="{}" loading="lazy" referrerpolicy="no-referrer" sandbox="allow-scripts allow-same-origin allow-presentation" allowfullscreen></iframe>"#,
                                html_escape(&safe_src)
                            );
                            if seen_videos.insert(safe_src) {
                                video_embeds.push(iframe_html.clone());
                            }
                            out_html.push_str(&format!(
                                r#"<div class="video-container">{}</div>"#,
                                iframe_html
                            ));
                        }
                    }
                    return;
                }

                let allowed_container_tag = matches!(
                    tag.as_str(),
                    "article"
                        | "main"
                        | "section"
                        | "div"
                        | "p"
                        | "h1"
                        | "h2"
                        | "h3"
                        | "h4"
                        | "h5"
                        | "h6"
                        | "ul"
                        | "ol"
                        | "li"
                        | "blockquote"
                        | "pre"
                        | "code"
                        | "em"
                        | "strong"
                        | "b"
                        | "i"
                        | "u"
                        | "s"
                        | "small"
                        | "sub"
                        | "sup"
                        | "figure"
                        | "figcaption"
                        | "table"
                        | "thead"
                        | "tbody"
                        | "tr"
                        | "th"
                        | "td"
                        | "span"
                        | "a"
                        | "img"
                        | "br"
                        | "hr"
                );

                if !allowed_container_tag {
                    for child in node.children() {
                        Self::serialize_sanitized_node(
                            child,
                            base,
                            out_html,
                            out_text,
                            video_embeds,
                            seen_videos,
                        );
                    }
                    return;
                }

                match tag.as_str() {
                    "br" | "hr" => {
                        out_html.push('<');
                        out_html.push_str(&tag);
                        out_html.push('>');
                    }
                    "img" => {
                        let raw_src = el_data
                            .attr("src")
                            .or_else(|| el_data.attr("data-src"))
                            .unwrap_or("");
                        if let Some(safe_src) = Self::resolve_public_url(raw_src, base) {
                            let alt = el_data.attr("alt").unwrap_or("");
                            out_html.push_str(&format!(
                                r#"<img src="{}" alt="{}" loading="lazy" />"#,
                                html_escape(&safe_src),
                                html_escape(alt)
                            ));
                        }
                    }
                    "a" => {
                        if let Some(href) = el_data
                            .attr("href")
                            .and_then(|h| Self::resolve_public_url(h, base))
                        {
                            out_html.push_str(&format!(
                                r#"<a href="{}" rel="noreferrer noopener">"#,
                                html_escape(&href)
                            ));
                            for child in node.children() {
                                Self::serialize_sanitized_node(
                                    child,
                                    base,
                                    out_html,
                                    out_text,
                                    video_embeds,
                                    seen_videos,
                                );
                            }
                            out_html.push_str("</a>");
                        } else {
                            for child in node.children() {
                                Self::serialize_sanitized_node(
                                    child,
                                    base,
                                    out_html,
                                    out_text,
                                    video_embeds,
                                    seen_videos,
                                );
                            }
                        }
                    }
                    _ => {
                        out_html.push('<');
                        out_html.push_str(&tag);
                        out_html.push('>');
                        for child in node.children() {
                            Self::serialize_sanitized_node(
                                child,
                                base,
                                out_html,
                                out_text,
                                video_embeds,
                                seen_videos,
                            );
                        }
                        out_html.push_str("</");
                        out_html.push_str(&tag);
                        out_html.push('>');
                    }
                }
            }
            _ => {
                for child in node.children() {
                    Self::serialize_sanitized_node(
                        child,
                        base,
                        out_html,
                        out_text,
                        video_embeds,
                        seen_videos,
                    );
                }
            }
        }
    }

    fn extract_and_sanitize_dom(
        doc: &Html,
        base: Option<&Url>,
    ) -> (String, String, Vec<String>) {
        let candidate_selectors = [
            "article",
            "main",
            r#"[role="main"]"#,
            ".post-content",
            ".article-body",
            "body",
        ];

        let mut selected_root: Option<ElementRef<'_>> = None;
        for sel_str in candidate_selectors {
            if let Ok(sel) = Selector::parse(sel_str) {
                if let Some(el) = doc.select(&sel).next() {
                    let text_len = el.text().map(|t| t.trim().len()).sum::<usize>();
                    if text_len > 40 || sel_str == "body" {
                        selected_root = Some(el);
                        break;
                    }
                }
            }
        }

        let mut out_html = String::new();
        let mut out_text = String::new();
        let mut video_embeds = Vec::new();
        let mut seen_videos = HashSet::new();

        if let Some(root) = selected_root {
            for child in root.children() {
                Self::serialize_sanitized_node(
                    child,
                    base,
                    &mut out_html,
                    &mut out_text,
                    &mut video_embeds,
                    &mut seen_videos,
                );
            }
        } else {
            Self::serialize_sanitized_node(
                *doc.root_element(),
                base,
                &mut out_html,
                &mut out_text,
                &mut video_embeds,
                &mut seen_videos,
            );
        }

        let compact_text = out_text.split_whitespace().collect::<Vec<_>>().join(" ");
        (out_html, compact_text, video_embeds)
    }
}

fn html_escape(s: &str) -> String {
    let mut escaped = String::with_capacity(s.len());
    for ch in s.chars() {
        match ch {
            '&' => escaped.push_str("&amp;"),
            '<' => escaped.push_str("&lt;"),
            '>' => escaped.push_str("&gt;"),
            '"' => escaped.push_str("&quot;"),
            '\'' => escaped.push_str("&#39;"),
            other => escaped.push(other),
        }
    }
    escaped
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_extract_article_basic() {
        let html = r#"
            <!DOCTYPE html>
            <html>
            <head>
                <title>Test Page Title</title>
                <meta property="og:title" content="OpenGraph Article Title" />
                <meta name="author" content="Alice Satoshi" />
                <meta property="og:image" content="https://example.com/lead.jpg" />
            </head>
            <body>
                <header>Navigation and Site Header</header>
                <article>
                    <h1>OpenGraph Article Title</h1>
                    <p>This is the first paragraph of a high performance reader mode article.</p>
                    <p>Here is another paragraph containing important information for the reader.</p>
                    <iframe src="https://www.youtube.com/embed/dQw4w9WgXcQ"></iframe>
                    <div class="ad-banner"><div>Ad that should be removed</div></div>
                </article>
                <footer>Footer text</footer>
            </body>
            </html>
        "#;

        let article = NativeReaderEngine::extract_article(html, None);
        assert_eq!(article.title, "OpenGraph Article Title");
        assert_eq!(article.byline, Some("Alice Satoshi".to_string()));
        assert_eq!(
            article.lead_image,
            Some("https://example.com/lead.jpg".to_string())
        );
        assert!(article.has_video);
        assert!(article.content_html.contains("youtube.com/embed/dQw4w9WgXcQ"));
        assert!(!article.content_html.contains("Ad that should be removed"));
        assert!(!article.content_html.contains("Navigation and Site Header"));
        assert!(article.word_count > 10);
        assert_eq!(article.reading_time_minutes, 1);
    }

    #[test]
    fn test_reader_sanitizes_scripts_event_handlers_and_xss_metadata() {
        let html = r#"
            <!DOCTYPE html>
            <html>
            <head>
                <meta property="og:title" content="Hello <script>alert(1)</script>" />
                <meta name="author" content="Bob &quot;XSS&quot;" />
            </head>
            <body>
                <article>
                    <p onclick="alert(2)">Safe paragraph with <b>bold text</b>.</p>
                    <a href="javascript:alert(3)">Evil link</a>
                    <a href="/news/story.html">Relative link</a>
                    <img src="https://example.com/photo.jpg" onerror="alert(4)" />
                    <script>alert(5)</script>
                    <iframe src="https://evil.example/payload"></iframe>
                </article>
            </body>
            </html>
        "#;

        let article = NativeReaderEngine::extract_article(html, Some("https://example.com/blog/post"));
        assert!(!article.content_html.contains("onclick"));
        assert!(!article.content_html.contains("onerror"));
        assert!(!article.content_html.contains("javascript:"));
        assert!(!article.content_html.contains("<script"));
        assert!(!article.content_html.contains("evil.example"));
        assert!(article.content_html.contains("https://example.com/news/story.html"));

        let rendered = NativeReaderEngine::generate_reader_html(&article, "dark", 999);
        assert!(rendered.contains("42px"));
        assert!(!rendered.contains("<script>alert(1)</script>"));
    }

    #[test]
    fn test_generate_reader_html() {
        let article = ExtractedArticle {
            title: "Super Fast Browser Article".to_string(),
            byline: Some("Kaspa Team".to_string()),
            lead_image: Some("https://kaspa.org/banner.jpg".to_string()),
            content_html: "<p>Article text goes here.</p>".to_string(),
            text_content: "Article text goes here.".to_string(),
            word_count: 4,
            reading_time_minutes: 1,
            has_video: false,
            video_embeds: Vec::new(),
        };

        let html = NativeReaderEngine::generate_reader_html(&article, "dark", 18);
        assert!(html.contains("Super Fast Browser Article"));
        assert!(html.contains("Kaspa Team"));
        assert!(html.contains("https://kaspa.org/banner.jpg"));
        assert!(html.contains("18px"));
    }
}
