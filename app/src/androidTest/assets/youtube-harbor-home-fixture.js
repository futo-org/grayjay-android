function runYouTubeHarborHomeFixture(snippets, mode) {
    class ScriptException extends Error {}
    class ScriptLoginRequiredException extends ScriptException {}
    class VideoPager { constructor(results, hasMore) { this.results = results; this.hasMore = hasMore; } }
    class PlatformVideo { constructor(value) { Object.assign(this, value); } }
    class PlatformID { constructor(platform, value) { this.value = value; } }
    class PlatformAuthorLink { constructor(id, name, url) { Object.assign(this, {id, name, url}); } }
    class Thumbnails { constructor(sources) { this.sources = sources; } }
    class Thumbnail { constructor(url) { this.url = url; } }
    class TextDecoder { decode(bytes) { return decodeURIComponent(Array.from(bytes, x => '%' + x.toString(16).padStart(2, '0')).join('')); } }
    const state = {harbor: 0, metadata: 0, youtube: 0, privateRequests: 0, urls: [], toasts: 0};
    const source = {renewAuthentication() {}};
    const URL_BASE = "https://www.youtube.com";
    const USER_AGENT_WINDOWS = "fixture";
    const PLATFORM = "YouTube";
    const config = {id: "fixture"};
    const _settings = {fallback_home_trending: true};
    if(mode === "disabled") _settings.useHarborHomeFallback = false;
    if(mode === "no-fallback") _settings.fallback_home_trending = false;
    let _prefetchHomeAuth = null;
    let _prefetchHomeUsed = true;
    const _clientContextAuth = {LOGGED_IN: true};
    const URL_HOME = URL_BASE;
    const URL_CONTEXT_M = "https://m.youtube.com";
    const USE_MOBILE_PAGES = false;
    const canUse = () => true;
    const log = () => {};
    const useBrowseApi = () => true;
    const browseFeed = () => ({contents: {tabs: [{videos: []}]}});
    const requestInitialData = url => {
        state.categoryReads = (state.categoryReads ?? 0) + 1;
        if(mode === 'youtube-category-failure' && url.endsWith('/gaming')) throw Error('Category unavailable');
        const ids = url.endsWith('/gaming') ? [0,2,4] : [1,3];
        return {contents: ids.map(i => url.endsWith('/gaming') ? {videoCardRenderer: {videoId: id(i)}} : {defaultPromoPanelRenderer: {navigationEndpoint: {watchEndpoint: {videoId: id(i)}}}})};
    };
    const extractPage_Tabs = data => data.contents.tabs;
    const extractChannelBrowseId = url => url.split('/channel/')[1] ?? null;
    const bridge = {isLoggedIn: () => false, toast() { state.toasts++; }};
    source.getTrending = () => { state.youtube++; return new VideoPager([{name: "YouTube fallback"}], false); };
    const varint = value => {
        const bytes = [];
        do { const byte = value % 128; value = Math.floor(value / 128); bytes.push(byte | (value ? 128 : 0)); } while(value);
        return bytes;
    };
    const field = (number, bytes) => [number * 8 + 2, ...varint(bytes.length), ...bytes];
    const string = (number, value) => field(number, Array.from(unescape(encodeURIComponent(value)), c => c.charCodeAt(0)));
    const item = (url, comments = 1) => {
        const link = [...string(1, 'Community title'), ...string(4, url)];
        return field(1, [...field(1, field(1, link)), 16, ...varint(comments)]);
    };
    const frame = (bytes, flags = 0) => [flags, 0, 0, Math.floor(bytes.length / 256), bytes.length % 256, ...bytes];
    const id = index => 'A' + String(index).padStart(10, '0');
    const rows = [];
    const count = mode === "pagination" ? 25 : 3;
    for(let i = 0; i < count; i++) rows.push(...item(URL_BASE + '/watch?v=' + id(i), i + 1));
    if(mode === "deduplicate") rows.push(...item('https://youtu.be/' + id(0)), ...item('https://www.youtube.com.evil.example/watch?v=' + id(4)), ...item('https://youtube.com@evil.example/watch?v=' + id(5)), ...item('https://evil.example/watch?v=' + id(6)), ...item(URL_BASE + '/watch?v=short'));
    const success = [...frame(rows), ...frame(Array.from('grpc-status:0\r\n', c => c.charCodeAt(0)), 128)];
    const http = {
        POST(url, body, headers, useAuth, bytes) {
            state.harbor++;
            if(useAuth || headers.Authorization || headers.Cookie) state.privateRequests++;
            state.urls.push(url);
            state.sort = body[body.length - 1];
            if(!bytes || headers['Content-Type'] !== 'application/grpc-web+proto' || new DataView(body.buffer).getUint32(1) !== body.length - 5) throw Error('Bad gRPC request');
            let response = success;
            if(mode === "top-unavailable" && state.harbor === 1) response = [];
            if(mode === "failure") response = [];
            if(mode === "empty") response = [...frame([]), ...frame(Array.from('grpc-status:0\r\n', c => c.charCodeAt(0)), 128)];
            if(mode === "truncated") response = [0,0,0,0,50,1];
            if(mode === "trailer-error") response = [...frame(rows), ...frame(Array.from('grpc-status:13\r\n', c => c.charCodeAt(0)), 128)];
            if(mode === "compressed") response = frame(rows, 1);
            return {isOk: true, code: 200, body: new Uint8Array(response).buffer};
        },
        batch() {
            const urls = [];
            const batch = {
                GET(url, headers, useAuth) { if(useAuth || headers.Authorization || headers.Cookie) state.privateRequests++; urls.push(url); return batch; },
                execute() {
                    return urls.map(url => {
                        state.metadata++;
                        const video = decodeURIComponent(url.match(/[?&]url=([^&]+)/)[1]).match(/[?&]v=([\w-]{11})/)[1];
                        return {isOk: mode !== 'metadata-failure', code: mode === 'metadata-failure' ? 404 : 200,
                            body: JSON.stringify({title: 'Video ' + video, author_name: 'Creator', author_url: mode === 'invalid-author' ? 'https://evil.example/' : URL_BASE + '/channel/UCfixture'})};
                    });
                }
            };
            return batch;
        }
    };
    const functions = eval(snippets + "\n({getYouTubeCategoryHome, homeVideoId})");
    let page = mode.startsWith("youtube-") ? functions.getYouTubeCategoryHome() : source.getHome();
    state.titles = page.results.map(v => v.name);
    state.duration = page.results[0]?.duration;
    state.views = page.results[0]?.viewCount;
    state.author = page.results[0]?.author?.name;
    if(mode === "pagination") {
        const all = page.results.map(v => v.url);
        while(page.hasMore) { page = page.nextPage(); all.push(...page.results.map(v => v.url)); }
        state.total = all.length;
        state.unique = new Set(all).size;
    }
    if(mode === "cache") {
        source.getHome();
        state.secondHarbor = state.harbor;
        state.secondMetadata = state.metadata;
    }
    if(mode === "failure") { source.getHome(); state.secondHarbor = state.harbor; }
    state.validIds = [functions.homeVideoId('https://youtu.be/' + id(0)), functions.homeVideoId(URL_BASE + '/shorts/' + id(0)), functions.homeVideoId(URL_BASE + '/live/' + id(0))];
    return JSON.stringify(state);
}
