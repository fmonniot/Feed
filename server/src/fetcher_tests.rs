//! Feed Fetcher unit tests.

#[cfg(test)]
mod tests {
    use crate::db::Feed;
    use crate::fetcher::{
        FeedFetcher, FetchContent, LINK_STATUS_UNPROBEABLE, MAX_RAW_BODY_BYTES,
        MAX_TRANSIENT_PROBE_AGE_SECS, TRANSIENT_BACKOFF_SECS, extract_line_col,
        probe_pending_links,
    };
    use crate::test_utils::{MockFeedServer, TestDatabase};

    use serial_test::serial;
    use tracing_test::traced_test;
    use wiremock::{
        Mock, MockServer, ResponseTemplate,
        matchers::{method, path},
    };

    // ============================================================================
    // extract_line_col tests (F10 — tightened \bline\s+(\d+) matching)
    // ============================================================================

    #[test]
    fn test_extract_line_col_basic() {
        let (line, col) = extract_line_col("syntax error at line 12 column 7: bad token");
        assert_eq!(line, Some(12));
        assert_eq!(col, Some(7));
    }

    #[test]
    fn test_extract_line_col_ignores_outline_and_underline() {
        // "outline" and "underline" both contain the substring "line"; the old
        // first-occurrence-of-"line " logic would be fooled into reporting 9/3.
        let (line, col) = extract_line_col("outline 9 was underline 3 before line 42 column 5");
        assert_eq!(line, Some(42), "must skip 'outline'/'underline' word tails");
        assert_eq!(col, Some(5));
    }

    #[test]
    fn test_extract_line_col_only_outline_yields_no_line() {
        // No standalone "line N" token at all — must not borrow a number from
        // "outline 9".
        let (line, col) = extract_line_col("malformed outline 9 detected");
        assert_eq!(line, None);
        assert_eq!(col, None);
    }

    // ============================================================================
    // HTTP Conditional Requests Tests
    // ============================================================================

    #[tokio::test]
    #[serial]
    async fn test_fetch_conditional_with_etag_match() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_conditional_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher
            .fetch_conditional(&feed_url, Some("test-etag"), None)
            .await
            .unwrap();

        assert!(
            matches!(result.content, FetchContent::NotModified),
            "Should return 304 Not Modified when ETag matches"
        );
        assert_eq!(result.etag.as_ref().unwrap(), "test-etag");
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_conditional_no_match() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_conditional_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher
            .fetch_conditional(&feed_url, Some("different-etag"), Some("different-date"))
            .await
            .unwrap();

        assert!(
            matches!(result.content, FetchContent::Parsed(_)),
            "Should return parsed feed on 200 response"
        );
        assert_eq!(result.etag.as_ref().unwrap(), "test-etag");
        assert_eq!(
            result.last_modified.as_ref().unwrap(),
            "Mon, 02 Jan 2022 14:00:00 GMT"
        );
    }

    // ============================================================================
    // Feed Parsing Tests
    // ============================================================================

    #[tokio::test]
    #[serial]
    async fn test_parse_rss_feed() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_rss_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let parsed_feed = fetcher.fetch_and_parse(&feed_url).await.unwrap();

        assert!(parsed_feed.title.as_ref().is_some());
        assert_eq!(parsed_feed.title.as_ref().unwrap().content, "Test RSS Feed");
        assert_eq!(parsed_feed.entries.len(), 2);
    }

    // ============================================================================
    // Error Handling Tests
    // ============================================================================

    #[tokio::test]
    #[serial]
    async fn test_fetch_network_error() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_error_feed(404).await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher.fetch_and_parse(&feed_url).await;

        assert!(result.is_err(), "Should return error on 404 response");
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_and_parse_http_error_reports_status() {
        // A 403 (e.g. a Cloudflare bot-challenge on the add/update-feed validation
        // path) must surface the HTTP status in the error, not collapse into a
        // context-free XML parse failure.
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_error_feed(403).await;

        let fetcher = FeedFetcher::new().unwrap();
        let err = fetcher.fetch_and_parse(&feed_url).await.unwrap_err();
        let msg = err.to_string();
        assert!(
            msg.contains("403"),
            "HTTP failure should surface the status code, got: {msg}"
        );
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_and_parse_html_body_reports_content_type() {
        // A 200 whose body is an HTML challenge page (not a feed) must surface its
        // content-type so the operator can tell it apart from a malformed feed.
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_html_challenge_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let err = fetcher.fetch_and_parse(&feed_url).await.unwrap_err();
        let msg = err.to_string();
        assert!(
            msg.contains("text/html"),
            "A non-feed HTML body should surface its content-type, got: {msg}"
        );
    }

    const SAMPLE_RSS: &str = r#"<?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"><channel><title>Gzip Feed</title>
        <item><guid>g1</guid><title>Item</title><link>https://example.com/1</link></item>
        </channel></rss>"#;

    #[tokio::test]
    #[serial]
    async fn test_fetch_and_parse_advertises_accept_and_encoding() {
        // A bare request with no Accept / Accept-Encoding headers is an easy
        // bot-signal for a CDN (Cloudflare) to serve a challenge page instead of
        // the feed. Assert the fetcher advertises feed content-types and compression.
        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/feed"))
            .respond_with(
                ResponseTemplate::new(200).set_body_raw(SAMPLE_RSS, "application/rss+xml"),
            )
            .mount(&server)
            .await;

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .fetch_and_parse(&format!("{}/feed", server.uri()))
            .await
            .unwrap();

        let requests = server.received_requests().await.expect("recorded requests");
        let req = requests.first().expect("exactly one request");
        let accept = req
            .headers
            .get("accept")
            .and_then(|v| v.to_str().ok())
            .unwrap_or("");
        assert!(
            accept.contains("application/rss+xml") && accept.contains("application/atom+xml"),
            "Accept header should advertise feed content-types, got: {accept:?}"
        );
        let accept_encoding = req
            .headers
            .get("accept-encoding")
            .and_then(|v| v.to_str().ok())
            .unwrap_or("");
        assert!(
            accept_encoding.contains("gzip"),
            "Accept-Encoding should advertise gzip, got: {accept_encoding:?}"
        );
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_and_parse_decodes_gzip_body() {
        // Reproduces the failure mode where a gzip-encoded feed body reaches the
        // parser undecoded and fails (as JSON/binary, not a feed). With transparent
        // decompression enabled, a `Content-Encoding: gzip` feed parses normally.
        use flate2::{Compression, write::GzEncoder};
        use std::io::Write;

        let mut encoder = GzEncoder::new(Vec::new(), Compression::default());
        encoder.write_all(SAMPLE_RSS.as_bytes()).unwrap();
        let gzipped = encoder.finish().unwrap();

        let server = MockServer::start().await;
        Mock::given(method("GET"))
            .and(path("/gzip-feed"))
            .respond_with(
                ResponseTemplate::new(200)
                    .set_body_raw(gzipped, "application/rss+xml")
                    .insert_header("content-encoding", "gzip"),
            )
            .mount(&server)
            .await;

        let fetcher = FeedFetcher::new().unwrap();
        let feed = fetcher
            .fetch_and_parse(&format!("{}/gzip-feed", server.uri()))
            .await
            .expect("gzip-encoded feed should decode and parse");
        assert_eq!(feed.title.unwrap().content, "Gzip Feed");
        assert_eq!(feed.entries.len(), 1);
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_timeout_error() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_timeout_feed().await;

        // Create fetcher with very short timeout for this test
        let mut fetcher = FeedFetcher::new().unwrap();
        fetcher.client = reqwest::Client::builder()
            .timeout(std::time::Duration::from_millis(500)) // Very short timeout
            .user_agent("RSSAggregator/1.0")
            .build()
            .unwrap();

        // The mock server delays 2 seconds, so this should timeout
        let result = fetcher.fetch_and_parse(&feed_url).await;

        assert!(
            result.is_err(),
            "Should timeout when request takes too long"
        );
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_malformed_xml() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_malformed_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher.fetch_and_parse(&feed_url).await;

        assert!(result.is_err(), "Should return error on malformed XML");
    }

    #[tokio::test]
    #[serial]
    async fn test_fetch_conditional_malformed_returns_parse_failed() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_malformed_feed().await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher
            .fetch_conditional(&feed_url, None, None)
            .await
            .unwrap();

        assert!(
            matches!(result.content, FetchContent::ParseFailed { .. }),
            "fetch_conditional should return ParseFailed (not Err) on parse errors"
        );
    }

    // ============================================================================
    // Link probe tests (#59 — ERR-9, adapted for #64 — out-of-band probe job)
    // ============================================================================

    /// `process_feed` no longer probes links inline (#64): newly inserted
    /// articles must have `link_status = NULL` right after a fetch, regardless
    /// of whether their link is reachable.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_does_not_probe_links_inline() {
        let mock_server = MockFeedServer::new().await;
        let (feed_url, _article1_url, _article2_url) =
            mock_server.setup_rss_feed_local_links().await;
        // Deliberately do NOT set up HEAD endpoints — if `process_feed` tried to
        // probe inline, the request would fail with a connection/method error.
        // Its absence here (and link_status staying NULL below) proves probing
        // has moved out of the fetch loop entirely.

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        assert_eq!(articles.len(), 2);

        for article in &articles {
            assert!(
                article.link_status.is_none(),
                "link_status should stay NULL after process_feed; probing is out-of-band (#64)"
            );
        }
    }

    /// `process_feed` stores the entry author's name on the article. feed-rs 3
    /// made `Person::name` an `Option<String>`, so this guards the extraction.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_stores_entry_author() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_atom_feed().await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        assert_eq!(articles.len(), 1);
        assert_eq!(articles[0].author.as_deref(), Some("Test Author"));
    }

    /// Run `process_feed` against `feed_url` and return the stored articles'
    /// `(guid, published)` pairs, sorted by guid.
    async fn process_and_collect_published(feed_url: &str) -> Vec<(String, Option<i64>)> {
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.to_string(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        FeedFetcher::new()
            .unwrap()
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let mut out: Vec<_> = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap()
            .into_iter()
            .map(|a| (a.guid, a.published))
            .collect();
        out.sort();
        out
    }

    /// `process_feed` stores an RSS item's `pubDate` as Unix seconds. feed-rs
    /// 3.1 moved its date fields from chrono to `jiff::ZonedDateTime`, so this
    /// guards the conversion.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_stores_rss_pubdate_as_unix_seconds() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_rss_feed().await;

        let published = process_and_collect_published(&feed_url).await;
        assert_eq!(
            published,
            vec![
                // Mon, 02 Jan 2022 12:00:00 +0000
                ("test-article-1".to_string(), Some(1_641_124_800)),
                // Mon, 02 Jan 2022 13:00:00 +0000
                ("test-article-2".to_string(), Some(1_641_128_400)),
            ]
        );
    }

    /// An Atom entry without `<published>` falls back to `<updated>`.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_falls_back_to_atom_updated() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_atom_feed().await;

        let published = process_and_collect_published(&feed_url).await;
        assert_eq!(
            published,
            // 2022-01-02T12:00:00Z
            vec![("test-article-1".to_string(), Some(1_641_124_800))]
        );
    }

    /// The out-of-band `probe_pending_links` job picks up articles left with
    /// `link_status IS NULL` by the fetch loop and fills them in.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_fills_in_null_statuses() {
        let mock_server = MockFeedServer::new().await;
        let (feed_url, _article1_url, _article2_url) =
            mock_server.setup_rss_feed_local_links().await;
        mock_server.setup_head_endpoint("/article1", 200).await;
        mock_server.setup_head_endpoint("/article2", 404).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        // Drive the background job directly instead of the fetch loop.
        let probed = probe_pending_links(&fetcher.client, &test_db.db, 50, 10)
            .await
            .unwrap();
        assert_eq!(probed, 2, "both pending articles should be probed");

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        assert_eq!(articles.len(), 2);

        let a1 = articles
            .iter()
            .find(|a| a.guid == "local-article-1")
            .unwrap();
        assert_eq!(
            a1.link_status,
            Some(200),
            "article1 link should be probed as 200"
        );

        let a2 = articles
            .iter()
            .find(|a| a.guid == "local-article-2")
            .unwrap();
        assert_eq!(
            a2.link_status,
            Some(404),
            "article2 link should be probed as 404"
        );
    }

    /// Batching + concurrency: with a batch size smaller than the number of
    /// pending articles, only `batch_size` get probed per call, and repeated
    /// calls drain the rest — mirroring how the scheduled job would need
    /// multiple ticks to work through a large backlog. Also exercises the
    /// concurrency bound (`concurrency=2` against 5 pending links) to ensure
    /// probing still completes correctly when capped well below the batch size.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_respects_batch_size() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_rss_feed().await; // helper below adds 2 items

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();

        // Insert 5 articles directly with distinct http(s) links so link_status
        // starts NULL for all of them, independent of any feed XML fixture.
        for i in 0..5 {
            test_db
                .db
                .add_article(
                    feed_id,
                    &format!("batch-guid-{i}"),
                    Some("Title"),
                    None,
                    Some(&format!("{}/probe-{i}", mock_server.server.uri())),
                    None,
                    None,
                )
                .await
                .unwrap();
            mock_server
                .setup_head_endpoint(&format!("/probe-{i}"), 200)
                .await;
        }

        let fetcher = FeedFetcher::new().unwrap();

        // First batch: only 3 of the 5 pending articles are probed, with
        // concurrency capped at 2 in-flight requests.
        let probed_first = probe_pending_links(&fetcher.client, &test_db.db, 3, 2)
            .await
            .unwrap();
        assert_eq!(
            probed_first, 3,
            "first call should only probe batch_size articles"
        );

        let remaining = test_db
            .db
            .get_articles_with_null_link_status(10, 0)
            .await
            .unwrap();
        assert_eq!(
            remaining.len(),
            2,
            "2 articles should remain unprobed after a batch of 3"
        );

        // Second call drains the rest.
        let probed_second = probe_pending_links(&fetcher.client, &test_db.db, 10, 2)
            .await
            .unwrap();
        assert_eq!(
            probed_second, 2,
            "second call should drain the remaining batch"
        );

        let remaining_after = test_db
            .db
            .get_articles_with_null_link_status(10, 0)
            .await
            .unwrap();
        assert!(
            remaining_after.is_empty(),
            "no articles should remain unprobed after draining the backlog"
        );
    }

    /// A successful fetch must emit a log carrying the structured observability
    /// fields (`feed_id`, `item_count`, `outcome`, `duration_ms`) so journald
    /// entries are queryable with `jq` when `LOG_FORMAT=json`.
    #[tokio::test]
    #[serial]
    #[traced_test]
    async fn test_process_feed_emits_structured_fields() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_rss_feed().await; // 2 items

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        assert!(
            logs_contain(&format!("feed_id={feed_id}")),
            "expected the fetch log to carry feed_id"
        );
        assert!(
            logs_contain("item_count=2"),
            "expected the fetch log to carry item_count=2"
        );
        assert!(
            logs_contain("outcome=\"success\""),
            "expected the fetch log to carry outcome=\"success\""
        );
        assert!(
            logs_contain("duration_ms="),
            "expected the fetch log to carry duration_ms"
        );
    }

    /// A 410 (gone) fetch must emit structured fields with `item_count=0` and
    /// `outcome="gone"` so error-path log entries have the same schema as success.
    #[tokio::test]
    #[serial]
    #[traced_test]
    async fn test_process_feed_gone_emits_structured_fields() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_error_feed(410).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        assert!(
            logs_contain(&format!("feed_id={feed_id}")),
            "expected the gone log to carry feed_id"
        );
        assert!(
            logs_contain("item_count=0"),
            "expected the gone log to carry item_count=0"
        );
        assert!(
            logs_contain("outcome=\"gone\""),
            "expected the gone log to carry outcome=\"gone\""
        );
        assert!(
            logs_contain("duration_ms="),
            "expected the gone log to carry duration_ms"
        );
    }

    /// A parse-error fetch must emit structured fields with `item_count=0` and
    /// `outcome="parse_error"`.
    #[tokio::test]
    #[serial]
    #[traced_test]
    async fn test_process_feed_parse_error_emits_structured_fields() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_malformed_feed().await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        assert!(
            logs_contain(&format!("feed_id={feed_id}")),
            "expected the parse_error log to carry feed_id"
        );
        assert!(
            logs_contain("item_count=0"),
            "expected the parse_error log to carry item_count=0"
        );
        assert!(
            logs_contain("outcome=\"parse_error\""),
            "expected the parse_error log to carry outcome=\"parse_error\""
        );
        assert!(
            logs_contain("duration_ms="),
            "expected the parse_error log to carry duration_ms"
        );
    }

    // ============================================================================
    // F3 — fetcher hardening tests
    // ============================================================================

    /// A feed body whose byte length straddles MAX_RAW_BODY_BYTES such that the
    /// 256 KB cut falls inside a 4-byte UTF-8 codepoint must not panic.
    #[tokio::test]
    #[serial]
    async fn test_raw_body_truncation_at_multibyte_char_boundary() {
        // Build a body: (MAX_RAW_BODY_BYTES - 2) ASCII bytes followed by the
        // 4-byte codepoint U+1D11E ('𝄞'). The naive slice `&s[..MAX]` would
        // land at index MAX which is a continuation byte → panic.
        let prefix: &[u8] = b"<not-valid-xml>";
        let filler_len = MAX_RAW_BODY_BYTES - 2 - prefix.len();
        let mut body = prefix.to_vec();
        body.extend(std::iter::repeat_n(b'a', filler_len));
        // 4-byte UTF-8 codepoint '𝄞' (U+1D11E) = F0 9D 84 9E
        body.extend_from_slice(&[0xF0, 0x9D, 0x84, 0x9E]);
        // Sanity: byte at MAX is a continuation byte (not a char boundary)
        assert_eq!(body[MAX_RAW_BODY_BYTES], 0x84);

        let mock_server = MockFeedServer::new().await;
        Mock::given(method("GET"))
            .and(path("/truncation-feed"))
            .respond_with(ResponseTemplate::new(200).set_body_raw(body, "application/rss+xml"))
            .mount(&mock_server.server)
            .await;

        let feed_url = format!("{}/truncation-feed", mock_server.server.uri());
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        // Must not panic; parse failure is expected, but truncation must be safe.
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let parse_error = test_db.db.get_parse_error(feed_id).await.unwrap();
        assert!(parse_error.is_some(), "ParseFailed should have been stored");
        // The stored raw_body must be shorter than MAX_RAW_BODY_BYTES bytes
        // and must be valid UTF-8 (no partial codepoint).
        if let Some(raw) = parse_error.unwrap().raw_body {
            assert!(raw.len() <= MAX_RAW_BODY_BYTES);
            assert!(std::str::from_utf8(raw.as_bytes()).is_ok());
        }
    }

    /// A HEAD probe that fails with a network error must emit a tracing::warn!
    /// containing the article URL and the error.
    #[tokio::test]
    #[serial]
    #[traced_test]
    async fn test_probe_error_emits_warn() {
        // Bind to port 0, capture the port, then release it so connections
        // to it get ECONNREFUSED immediately.
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        let dead_port = listener.local_addr().unwrap().port();
        drop(listener);
        let unreachable_url = format!("http://127.0.0.1:{}/article", dead_port);

        let mock_server = MockFeedServer::new().await;
        let feed_content = format!(
            r#"<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
            <channel>
              <title>Probe Warn Feed</title>
              <item>
                <guid>article-probe-fail</guid>
                <title>Article with unreachable link</title>
                <link>{unreachable_url}</link>
              </item>
            </channel>
            </rss>"#
        );
        Mock::given(method("GET"))
            .and(path("/probe-warn-feed"))
            .respond_with(
                ResponseTemplate::new(200)
                    .set_body_raw(feed_content.as_bytes().to_vec(), "application/rss+xml"),
            )
            .mount(&mock_server.server)
            .await;

        let feed_url = format!("{}/probe-warn-feed", mock_server.server.uri());
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        // Probing is now out-of-band (#64): drive the background job directly
        // to trigger (and observe) the failed HEAD probe.
        probe_pending_links(&fetcher.client, &test_db.db, 50, 10)
            .await
            .unwrap();

        assert!(
            logs_contain("HEAD probe failed"),
            "expected a warn log containing 'HEAD probe failed'"
        );
    }

    // ============================================================================
    // BUG-9 — ParseFailed must reset the consecutive-410 counter
    // ============================================================================

    /// A feed with ≥14 consecutive 410s (status "dead") that starts responding
    /// 200 with unparseable content must have its 410 counter reset to 0 so the
    /// derived `feed_status` becomes "parse_error" instead of remaining "dead".
    #[tokio::test]
    #[serial]
    async fn test_parse_failed_resets_consecutive_410_count() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_malformed_feed().await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();

        // Seed the feed with consecutive_410_count = 14 (dead threshold) and a
        // first_410_at timestamp so reset_feed_410_count has something to clear.
        sqlx::query(
            "UPDATE feeds SET consecutive_410_count = 14, first_410_at = 1000 WHERE id = ?",
        )
        .bind(feed_id)
        .execute(&test_db.db.pool)
        .await
        .unwrap();

        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 14,
            first_410_at: Some(1000),
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        // Verify the 410 counter was reset.
        let row = sqlx::query_as::<_, Feed>("SELECT * FROM feeds WHERE id = ?")
            .bind(feed_id)
            .fetch_one(&test_db.db.pool)
            .await
            .unwrap();
        assert_eq!(
            row.consecutive_410_count, 0,
            "ParseFailed should reset consecutive_410_count to 0"
        );
        assert!(
            row.first_410_at.is_none(),
            "ParseFailed should clear first_410_at"
        );
        assert_eq!(
            row.error_count, 1,
            "ParseFailed should increment error_count"
        );

        // Verify a parse error was recorded (status should be "parse_error", not "dead").
        let parse_error = test_db.db.get_parse_error(feed_id).await.unwrap();
        assert!(
            parse_error.is_some(),
            "ParseFailed should store a parse error record"
        );
    }

    /// Non-http(s) article links (mailto:, magnet:, schemeless) must be silently
    /// skipped — no network call, no crash, no warn logged.
    #[tokio::test]
    #[serial]
    #[traced_test]
    async fn test_probe_skips_non_http_schemes() {
        let mock_server = MockFeedServer::new().await;
        let feed_content = r#"<?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0">
            <channel>
              <title>Scheme Skip Feed</title>
              <item>
                <guid>article-mailto</guid>
                <title>mailto link</title>
                <link>mailto:someone@example.com</link>
              </item>
              <item>
                <guid>article-magnet</guid>
                <title>magnet link</title>
                <link>magnet:?xt=urn:btih:deadbeef</link>
              </item>
              <item>
                <guid>article-schemeless</guid>
                <title>schemeless link</title>
                <link>example.com/no-scheme</link>
              </item>
            </channel>
            </rss>"#;
        Mock::given(method("GET"))
            .and(path("/scheme-skip-feed"))
            .respond_with(
                ResponseTemplate::new(200).set_body_raw(feed_content, "application/rss+xml"),
            )
            .mount(&mock_server.server)
            .await;

        let feed_url = format!("{}/scheme-skip-feed", mock_server.server.uri());
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        assert!(
            !logs_contain("HEAD probe failed"),
            "non-http(s) schemes should be silently skipped, not logged as errors"
        );
        assert!(
            !logs_contain("HEAD probe timed out"),
            "non-http(s) schemes should not trigger a timeout"
        );
    }

    // ============================================================================
    // Metrics recording tests (Phase 4 — verify process_feed updates counters)
    // ============================================================================

    /// A 410 Gone response must increment `feed_fetch_failure_total` when a
    /// `Metrics` instance is provided.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_metrics_410_records_failure() {
        use crate::metrics::Metrics;

        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_error_feed(410).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let metrics = Metrics::new();
        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, Some(&metrics))
            .await
            .unwrap();

        let snap = metrics.snapshot();
        assert_eq!(
            snap.feed_fetch_failure_total, 1,
            "410 Gone should record a feed failure"
        );
        assert_eq!(
            snap.feed_fetch_success_total, 0,
            "410 Gone should not record a feed success"
        );
    }

    /// A parse error must increment `feed_fetch_failure_total`.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_metrics_parse_error_records_failure() {
        use crate::metrics::Metrics;

        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_malformed_feed().await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let metrics = Metrics::new();
        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, Some(&metrics))
            .await
            .unwrap();

        let snap = metrics.snapshot();
        assert_eq!(
            snap.feed_fetch_failure_total, 1,
            "parse error should record a feed failure"
        );
        assert_eq!(
            snap.feed_fetch_success_total, 0,
            "parse error should not record a feed success"
        );
    }

    /// A successful fetch must increment `feed_fetch_success_total` and
    /// `articles_inserted_total`.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_metrics_success_records_success_and_articles() {
        use crate::metrics::Metrics;

        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_rss_feed().await; // 2 articles

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let metrics = Metrics::new();
        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, Some(&metrics))
            .await
            .unwrap();

        let snap = metrics.snapshot();
        assert_eq!(
            snap.feed_fetch_success_total, 1,
            "successful fetch should record a feed success"
        );
        assert_eq!(
            snap.feed_fetch_failure_total, 0,
            "successful fetch should not record a feed failure"
        );
        assert_eq!(
            snap.articles_inserted_total, 2,
            "successful fetch with 2 new articles should record 2 articles inserted"
        );
    }

    /// Once an article has a `link_status` set, `probe_pending_links` must not
    /// re-probe it — the `link_status IS NULL` filter in
    /// `get_articles_with_null_link_status` is what keeps already-probed
    /// articles out of future batches.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_does_not_reprobe_articles_with_status() {
        let mock_server = MockFeedServer::new().await;
        let (feed_url, _a1, _a2) = mock_server.setup_rss_feed_local_links().await;
        mock_server.setup_head_endpoint("/article1", 200).await;
        mock_server.setup_head_endpoint("/article2", 404).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = Feed {
            id: feed_id,
            url: feed_url.clone(),
            title: None,
            last_fetched: None,
            fetch_interval_minutes: 60,
            error_count: 0,
            etag: None,
            last_modified: None,
            category_id: None,
            custom_title: None,
            is_paused: false,
            consecutive_410_count: 0,
            first_410_at: None,
            retry_after: None,
            consecutive_not_modified: 0,
            last_error_kind: None,
            last_http_status: None,
            position: 0,
        };

        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        // First probe batch — both articles are NULL, both get probed.
        let probed_first = probe_pending_links(&fetcher.client, &test_db.db, 50, 10)
            .await
            .unwrap();
        assert_eq!(probed_first, 2);

        // Reconfigure article1's HEAD endpoint to a different status. If the
        // job re-probed already-checked articles, this would flip its
        // link_status; it must not.
        mock_server.setup_head_endpoint("/article1", 500).await;

        let probed_second = probe_pending_links(&fetcher.client, &test_db.db, 50, 10)
            .await
            .unwrap();
        assert_eq!(
            probed_second, 0,
            "no articles should be pending after the first batch probed them all"
        );

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        let a1 = articles
            .iter()
            .find(|a| a.guid == "local-article-1")
            .unwrap();
        assert_eq!(
            a1.link_status,
            Some(200),
            "link_status should retain the first probe's result, not be overwritten"
        );
    }

    /// Queue-drain guarantee: articles with `link = NULL` or a non-http(s)
    /// scheme are written [`LINK_STATUS_UNPROBEABLE`] immediately so they leave
    /// the queue permanently. A valid http article alongside them is still
    /// probed normally and must not be starved.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_handles_unprobeable_articles() {
        let mock_server = MockFeedServer::new().await;
        mock_server.setup_head_endpoint("/ok", 200).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db
            .db
            .add_feed("https://example.com/feed.xml", 30)
            .await
            .unwrap();

        // Article with no link at all.
        test_db
            .db
            .add_article(feed_id, "null-link", Some("Title"), None, None, None, None)
            .await
            .unwrap();

        // Article with a non-http scheme — probe_article_link would silently
        // skip it but also return None (same as a network error), causing
        // starvation before the fix.
        test_db
            .db
            .add_article(
                feed_id,
                "ftp-link",
                Some("Title"),
                None,
                Some("ftp://example.com/file.rss"),
                None,
                None,
            )
            .await
            .unwrap();

        // A valid http article — must not be blocked by the two above.
        let ok_url = format!("{}/ok", mock_server.server.uri());
        test_db
            .db
            .add_article(
                feed_id,
                "http-link",
                Some("Title"),
                None,
                Some(&ok_url),
                None,
                None,
            )
            .await
            .unwrap();

        let fetcher = FeedFetcher::new().unwrap();
        let handled = probe_pending_links(&fetcher.client, &test_db.db, 10, 5)
            .await
            .unwrap();
        assert_eq!(handled, 3, "all 3 articles must be handled in one batch");

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();

        let null_link = articles.iter().find(|a| a.guid == "null-link").unwrap();
        assert_eq!(
            null_link.link_status,
            Some(LINK_STATUS_UNPROBEABLE),
            "null-link article must receive the unprobeable sentinel"
        );

        let ftp_link = articles.iter().find(|a| a.guid == "ftp-link").unwrap();
        assert_eq!(
            ftp_link.link_status,
            Some(LINK_STATUS_UNPROBEABLE),
            "non-http(s) article must receive the unprobeable sentinel"
        );

        let http_link = articles.iter().find(|a| a.guid == "http-link").unwrap();
        assert_eq!(
            http_link.link_status,
            Some(200),
            "valid http article must be probed with its actual status"
        );

        // None of the three articles must still be in the pending queue.
        let remaining = test_db
            .db
            .get_articles_with_null_link_status(10, 0)
            .await
            .unwrap();
        assert!(
            remaining.is_empty(),
            "no articles should remain in the pending queue after all are handled"
        );
    }

    /// Backoff gate: an article whose HEAD probe fails transiently (network
    /// error) must have `link_checked_at` recorded so it is skipped on the
    /// very next call — preventing the dead-host hammering that the old code
    /// caused by leaving `link_status` NULL with no back-off.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_backoff_defers_transient_failures() {
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db
            .db
            .add_feed("https://example.com/feed.xml", 30)
            .await
            .unwrap();

        // Port 1 on loopback always refuses connections immediately, giving
        // a deterministic network error without any mock setup.
        test_db
            .db
            .add_article(
                feed_id,
                "unreachable",
                Some("Title"),
                None,
                Some("http://127.0.0.1:1/probe"),
                None,
                None,
            )
            .await
            .unwrap();

        let fetcher = FeedFetcher::new().unwrap();

        // First call: probe fails, article is "handled" (attempt recorded).
        let handled_first = probe_pending_links(&fetcher.client, &test_db.db, 10, 5)
            .await
            .unwrap();
        assert_eq!(
            handled_first, 1,
            "first call must handle the failing article (record the attempt)"
        );

        // link_status must still be NULL (transient — eligible for retry).
        // Use i64::MAX as backoff_before so the just-set link_checked_at
        // doesn't exclude the article from this verification query.
        let pending_after_first = test_db
            .db
            .get_articles_with_null_link_status(10, i64::MAX)
            .await
            .unwrap();
        assert_eq!(
            pending_after_first.len(),
            1,
            "article link_status must stay NULL after a transient failure"
        );
        assert!(
            pending_after_first[0].link_checked_at.is_some(),
            "link_checked_at must be set after a transient failure"
        );

        // Second call immediately after: the article is within the backoff
        // window, so nothing is re-probed.
        let handled_second = probe_pending_links(&fetcher.client, &test_db.db, 10, 5)
            .await
            .unwrap();
        assert_eq!(
            handled_second, 0,
            "second call must skip the article still inside the backoff window"
        );
    }

    /// Age-based escalation: a link that only ever fails transiently but has
    /// been eligible for probing longer than `MAX_TRANSIENT_PROBE_AGE_SECS` is
    /// treated as a permanently-dead host and gets the unprobeable sentinel, so
    /// it stops churning the queue every backoff window forever.
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_escalates_old_transient_failures() {
        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db
            .db
            .add_feed("https://example.com/feed.xml", 30)
            .await
            .unwrap();

        // Unreachable host (port 1 refuses immediately), fetched well beyond the
        // escalation age so the transient failure is treated as permanent.
        let old_fetched_at = chrono::Utc::now().timestamp() - MAX_TRANSIENT_PROBE_AGE_SECS - 1;
        test_db
            .db
            .add_article_with_fetched_at(
                feed_id,
                "old-dead",
                Some("Title"),
                None,
                Some("http://127.0.0.1:1/probe"),
                None,
                None,
                old_fetched_at,
            )
            .await
            .unwrap();

        let fetcher = FeedFetcher::new().unwrap();
        let handled = probe_pending_links(&fetcher.client, &test_db.db, 10, 5)
            .await
            .unwrap();
        assert_eq!(handled, 1, "the failing article must be handled");

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        let dead = articles.iter().find(|a| a.guid == "old-dead").unwrap();
        assert_eq!(
            dead.link_status,
            Some(LINK_STATUS_UNPROBEABLE),
            "an old transient-failing link must escalate to the unprobeable sentinel"
        );

        // It must be gone from the pending queue for good — even ignoring the
        // backoff gate (i64::MAX cutoff), it no longer has link_status NULL.
        let remaining = test_db
            .db
            .get_articles_with_null_link_status(10, i64::MAX)
            .await
            .unwrap();
        assert!(
            remaining.is_empty(),
            "escalated dead link must not remain in the pending queue"
        );
    }

    /// Backoff-expiry eligibility: the deferral half of the backoff contract is
    /// pinned elsewhere; this pins the *other* half — once `link_checked_at` is
    /// older than the backoff window, the article becomes eligible again and is
    /// re-probed. Guards against `get_articles_with_null_link_status` ever
    /// dropping its `link_checked_at < ?` branch (which would strand every
    /// transient failure NULL forever while still passing the deferral test).
    #[tokio::test]
    #[serial]
    async fn test_probe_pending_links_reprobes_after_backoff_expires() {
        let mock_server = MockFeedServer::new().await;
        mock_server.setup_head_endpoint("/ok", 200).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db
            .db
            .add_feed("https://example.com/feed.xml", 30)
            .await
            .unwrap();

        // A reachable article that has already been probed once and deferred:
        // link_status still NULL but link_checked_at set just outside the
        // backoff window.
        let ok_url = format!("{}/ok", mock_server.server.uri());
        let article_id = test_db
            .db
            .add_article(
                feed_id,
                "expired",
                Some("Title"),
                None,
                Some(&ok_url),
                None,
                None,
            )
            .await
            .unwrap()
            .unwrap();
        let expired_check = chrono::Utc::now().timestamp() - TRANSIENT_BACKOFF_SECS - 1;
        test_db
            .db
            .set_link_checked_at(article_id, expired_check)
            .await
            .unwrap();

        let fetcher = FeedFetcher::new().unwrap();
        let handled = probe_pending_links(&fetcher.client, &test_db.db, 10, 5)
            .await
            .unwrap();
        assert_eq!(
            handled, 1,
            "an article whose backoff window has expired must be re-selected"
        );

        let articles = test_db
            .db
            .get_articles_by_feed(feed_id, 10, 0, None, None, None)
            .await
            .unwrap();
        let expired = articles.iter().find(|a| a.guid == "expired").unwrap();
        assert_eq!(
            expired.link_status,
            Some(200),
            "re-probed article must record its real status after the window expires"
        );
    }

    // ============================================================================
    // Politeness (§3.3): User-Agent, Retry-After parsing & deferral
    // ============================================================================

    /// The assembled User-Agent is `Feed (+<contact_url>)` — deliberately fixed
    /// (no build version) so it stays stable across releases for bot-protection
    /// allowlists (e.g. Cloudflare's verified-bot program) that require a fixed UA.
    #[test]
    fn test_build_user_agent_format() {
        use crate::fetcher::build_user_agent;
        assert_eq!(
            build_user_agent("https://example.com/contact"),
            "Feed (+https://example.com/contact)"
        );
    }

    /// The default fetcher's UA uses the built-in contact URL and no version suffix.
    #[test]
    fn test_default_user_agent_uses_builtin_contact() {
        use crate::fetcher::build_user_agent;
        let expected = build_user_agent(crate::settings::defaults::CONTACT_URL);
        assert_eq!(expected, "Feed (+https://github.com/fmonniot/Feed)");
    }

    /// `Retry-After` as delta-seconds parses to that many seconds.
    #[test]
    fn test_parse_retry_after_delta_seconds() {
        use crate::fetcher::parse_retry_after;
        let now = chrono::Utc::now();
        assert_eq!(parse_retry_after("120", now), Some(120));
        assert_eq!(parse_retry_after("  0 ", now), Some(0));
    }

    /// `Retry-After` as an HTTP-date parses to the delay until that date.
    #[test]
    fn test_parse_retry_after_http_date() {
        use crate::fetcher::parse_retry_after;
        // Fix "now" so the delta is deterministic.
        let now = chrono::DateTime::parse_from_rfc2822("Wed, 21 Oct 2015 07:28:00 GMT")
            .unwrap()
            .with_timezone(&chrono::Utc);
        // 5 minutes later.
        let secs = parse_retry_after("Wed, 21 Oct 2015 07:33:00 GMT", now).unwrap();
        assert_eq!(secs, 300);
    }

    /// A `Retry-After` HTTP-date in the past clamps to 0 (retry immediately).
    #[test]
    fn test_parse_retry_after_past_date_clamps_to_zero() {
        use crate::fetcher::parse_retry_after;
        let now = chrono::Utc::now();
        let secs = parse_retry_after("Wed, 21 Oct 2015 07:28:00 GMT", now).unwrap();
        assert_eq!(secs, 0);
    }

    /// An unparseable `Retry-After` yields `None` so the caller uses its default.
    #[test]
    fn test_parse_retry_after_unparseable_is_none() {
        use crate::fetcher::parse_retry_after;
        let now = chrono::Utc::now();
        assert_eq!(parse_retry_after("soon", now), None);
        assert_eq!(parse_retry_after("", now), None);
    }

    /// fetch_conditional surfaces 429 as a first-class RetryAfter outcome carrying
    /// the parsed delta-seconds delay.
    #[tokio::test]
    #[serial]
    async fn test_fetch_conditional_429_returns_retry_after() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_retry_after_feed(429, "120").await;

        let fetcher = FeedFetcher::new().unwrap();
        let result = fetcher
            .fetch_conditional(&feed_url, None, None)
            .await
            .unwrap();
        match result.content {
            FetchContent::RetryAfter {
                status,
                retry_after_seconds,
            } => {
                assert_eq!(status, 429);
                assert_eq!(retry_after_seconds, Some(120));
            }
            _ => panic!("expected RetryAfter, got a different variant"),
        }
    }

    /// process_feed honoring a 429 Retry-After defers the feed by >= the requested
    /// delay (sets retry_after) and does NOT increment error_count.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_429_retry_after_defers_feed() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_retry_after_feed(429, "300").await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = test_db.db.get_feed(feed_id).await.unwrap().unwrap();

        let before = chrono::Utc::now().timestamp();
        let fetcher = FeedFetcher::new().unwrap(); // respect_retry_after default = true
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let updated = test_db.db.get_feed(feed_id).await.unwrap().unwrap();
        let retry_after = updated.retry_after.expect("retry_after must be set");
        assert!(
            retry_after >= before + 300,
            "feed should be deferred by at least the Retry-After delay (300s); got {} vs {}",
            retry_after,
            before + 300
        );
        assert_eq!(
            updated.error_count, 0,
            "Retry-After is a polite deferral, not a failure — error_count must stay 0"
        );
    }

    /// 503 Service Unavailable is also honored as a Retry-After deferral.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_503_retry_after_defers_feed() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_retry_after_feed(503, "90").await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = test_db.db.get_feed(feed_id).await.unwrap().unwrap();

        let before = chrono::Utc::now().timestamp();
        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let updated = test_db.db.get_feed(feed_id).await.unwrap().unwrap();
        let retry_after = updated.retry_after.expect("retry_after must be set");
        assert!(retry_after >= before + 90);
        assert_eq!(updated.error_count, 0);
    }

    /// A 429 with no Retry-After header still defers, using the conservative default.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_429_no_header_uses_default_deferral() {
        use crate::fetcher::DEFAULT_RETRY_AFTER_SECONDS;
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_retry_after_feed_no_header(429).await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = test_db.db.get_feed(feed_id).await.unwrap().unwrap();

        let before = chrono::Utc::now().timestamp();
        let fetcher = FeedFetcher::new().unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let updated = test_db.db.get_feed(feed_id).await.unwrap().unwrap();
        let retry_after = updated.retry_after.expect("retry_after must be set");
        assert!(retry_after >= before + DEFAULT_RETRY_AFTER_SECONDS);
    }

    /// With respect_retry_after = false, a 429 falls back to the generic error path:
    /// error_count is incremented and retry_after is NOT set.
    #[tokio::test]
    #[serial]
    async fn test_process_feed_429_respect_disabled_counts_as_error() {
        let mock_server = MockFeedServer::new().await;
        let feed_url = mock_server.setup_retry_after_feed(429, "300").await;

        let test_db = TestDatabase::new().await.unwrap();
        let feed_id = test_db.db.add_feed(&feed_url, 30).await.unwrap();
        let feed = test_db.db.get_feed(feed_id).await.unwrap().unwrap();

        let fetcher = FeedFetcher::with_config(
            crate::settings::defaults::CONTACT_URL,
            false, // respect_retry_after = false
        )
        .unwrap();
        fetcher
            .process_feed(&test_db.db, &feed, None, None)
            .await
            .unwrap();

        let updated = test_db.db.get_feed(feed_id).await.unwrap().unwrap();
        assert_eq!(
            updated.error_count, 1,
            "with respect_retry_after=false, 429 must count as an error (backoff path)"
        );
        assert!(
            updated.retry_after.is_none(),
            "retry_after must NOT be set when the policy ignores Retry-After"
        );
    }
}
