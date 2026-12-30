package com.futo.platformplayer

/***
 * Plugins only tell if an url is content, not which kind. Post urls have to be recognized to not open them as a video.
 */
object PostUrl {
    private val REGEX_YOUTUBE = Regex("^https?://(www\\.|m\\.)?youtube\\.com/post/[^/?#]+.*", RegexOption.IGNORE_CASE);

    private const val VOTE_FRAGMENT = "#vote";

    fun isPostUrl(url: String): Boolean = REGEX_YOUTUBE.matches(url);

    /***
     * The plugin marks links to vote in a poll. These have to leave the app, as voting is only possible on the platform.
     */
    fun isVoteUrl(url: String): Boolean = isPostUrl(url) && url.endsWith(VOTE_FRAGMENT);
    fun withoutVote(url: String): String = url.removeSuffix(VOTE_FRAGMENT);
}
