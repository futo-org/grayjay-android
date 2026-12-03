function runYouTubeHomeAuthFixture(snippets, mode) {
    class ScriptException extends Error {}
    class ScriptLoginRequiredException extends ScriptException {}
    class RichGridPager { constructor(tab) { this.kind = "home"; this.results = tab.videos; } }
    class VideoPager { constructor(videos) { this.kind = "empty"; this.results = videos; } }
    const source = {renewAuthentication() { return true; }};
    const state = {renewals: 0, reads: 0, trending: 0};
    const signedIn = mode !== "guest-home";
    const fresh = {responseContext: {mainAppWebResponseContext: {loggedOut: false}}, contents: {tabs: [{videos: ["personalized"]}]}};
    const guest = {responseContext: {mainAppWebResponseContext: {loggedOut: true}}, contents: {tabs: [{videos: ["public"]}]}};
    let _prefetchHomeUsed = true;
    let _prefetchHomeAuth = null;
    const _clientContextAuth = {LOGGED_IN: true};
    const _settings = {fallback_home_trending: true};
    const URL_HOME = "https://www.youtube.com";
    const URL_CONTEXT_M = "https://m.youtube.com";
    const URL_BROWSE = "https://www.youtube.com/youtubei/v1/browse";
    const URL_BROWSE_MOBILE = "https://m.youtube.com/youtubei/v1/browse";
    const USE_MOBILE_PAGES = false;
    const USER_AGENT_TABLET = "fixture";
    const canUse = () => mode !== "no-capability";
    const log = () => {};
    const throwIfCaptcha = () => {};
    const getClientContext = () => ({INNERTUBE_CONTEXT: {client: {}}, INNERTUBE_API_KEY: "fixture"});
    const getAuthContextHeaders = () => ({});
    const extractPage_Tabs = data => data.contents?.tabs ?? [];
    const getInitialData = html => JSON.parse(html);
    const useBrowseApi = () => !mode.startsWith("page-") && mode !== "expired-page";
    const bridge = {
        isLoggedIn: () => signedIn,
        renewAuth: () => { state.renewals++; return mode !== "renewal-fails"; }
    };
    source.getTrending = () => { state.trending++; return {kind: "trending", results: []}; };
    let responses = [];
    const ok = data => ({code: 200, isOk: true, body: JSON.stringify(data)});
    const status = code => ({code, isOk: false, body: "error"});
    switch (mode) {
        case "api-logged-out": case "page-logged-out": case "no-capability": case "no-callback":
        case "renewal-fails": responses = [ok(guest), ok(fresh)]; break;
        case "api-401": case "page-401": responses = [status(401), ok(fresh)]; break;
        case "api-no-contents": responses = [ok({responseContext: guest.responseContext}), ok(fresh)]; break;
        case "retry-rejected": responses = [ok(guest), ok(guest)]; break;
        case "prefetch-logged-out-expired": responses = [ok(guest), ok(fresh)];
        case "prefetch-logged-out": _prefetchHomeUsed = false; _prefetchHomeAuth = guest; break;
        case "prefetch-context-expired": responses = [ok(guest), ok(fresh)];
        case "prefetch-context": _prefetchHomeUsed = false; _prefetchHomeAuth = {contents: guest.contents}; _clientContextAuth.LOGGED_IN = false; break;
        case "healthy-prefetch": _prefetchHomeUsed = false; _prefetchHomeAuth = fresh; break;
        case "empty-home": responses = [ok({...fresh, contents: {tabs: [{videos: []}]}})]; break;
        case "guest-home": responses = [ok(guest)]; break;
        case "server-error": responses = [status(500), status(500)]; break;
        case "rate-limited": responses = [status(429)]; break;
        case "expired-page": responses = [{code: 200, isOk: true, body: "<html>accounts/answer/61416</html>"}, ok(fresh)]; break;
    }
    if (mode === "no-callback") source.renewAuthentication = undefined;
    const http = {POST() { return read(); }, GET() { return read(); }};
    function read() { return responses[state.reads++] ?? ok(fresh); }
    eval(snippets);
    let result;
    try { result = source.getHome(); }
    catch (error) { state.error = error instanceof ScriptLoginRequiredException ? "login" : "other"; }
    state.kind = result?.kind ?? null;
    state.results = result?.results ?? null;
    return JSON.stringify(state);
}
function runYouTubeInitializationAuthFixture(snippets, mode) {
    class ScriptException extends Error {}
    class ScriptLoginRequiredException extends ScriptException {}
    const source = {renewAuthentication() {}};
    if(mode === 'missing-callback') source.renewAuthentication = undefined;
    const state = {renewals: 0, authenticatedReads: 0};
    const bridge = {isLoggedIn: () => true, renewAuth: () => { state.renewals++; return true; }, buildSpecVersion: 2};
    const canUse = () => true;
    const console = {log() {}};
    const log = () => {};
    const testOutdatedVersion = () => {};
    const setTimeout = () => {};
    const getJSDOM = () => {};
    const throwIfCaptcha = () => {};
    const getClientConfig = body => JSON.parse(body);
    const getInitialData = body => JSON.parse(body);
    const URL_CONTEXT = 'https://www.youtube.com';
    const URL_CONTEXT_M = 'https://m.youtube.com';
    const USER_AGENT_TABLET = 'fixture';
    const USE_MOBILE_PAGES = false;
    const IS_TESTING = false;
    const langDisplay = 'en', langRegion = 'US';
    const overrideHttpClient = null;
    let config, _settings, canBatchDummy, USE_ABR_VIDEOS, USE_IOS_LIVE_FALLBACK;
    let _clientContext, _clientContextAuth, _prefetchHomeUsed, _prefetchHome, _prefetchHomeAuth;
    const context = loggedIn => ({LOGGED_IN: loggedIn, INNERTUBE_CONTEXT: {client: {}}});
    const http = {batch() {
        const requests = [];
        return {
            DUMMY() { requests.push(false); return this; },
            GET(url, headers, useAuth) { requests.push(useAuth); return this; },
            execute() { return requests.map(useAuth => {
                if(useAuth) state.authenticatedReads++;
                const code = useAuth && mode === 'unauthorized' && state.renewals === 0 ? 401 : useAuth && mode === 'server-error' ? 500 : 200;
                const loggedIn = useAuth && (mode === 'healthy' || (state.renewals > 0 && mode !== 'still-signed-out'));
                return {code, isOk: code === 200, body: JSON.stringify(context(loggedIn))};
            }); }
        };
    }};
    eval(snippets);
    try {
        const saved = mode === 'cached-guest' ? JSON.stringify({clientContext: context(false), clientContextAuth: context(false)}) : undefined;
        const result = source.enable({}, {}, saved);
        state.loggedIn = result.LOGGED_IN;
    } catch(error) { state.error = error instanceof ScriptLoginRequiredException ? 'login' : 'other'; }
    return JSON.stringify(state);
}
