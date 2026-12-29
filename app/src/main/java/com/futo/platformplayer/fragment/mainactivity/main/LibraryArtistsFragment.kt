package com.futo.platformplayer.fragment.mainactivity.main

import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.GONE
import android.widget.LinearLayout.VISIBLE
import android.widget.Spinner
import android.widget.TextView
import androidx.core.widget.addTextChangedListener
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.futo.platformplayer.getCountString
import com.futo.platformplayer.R
import com.futo.platformplayer.UISlideOverlays
import com.futo.platformplayer.api.media.models.PlatformAuthorLink
import com.futo.platformplayer.api.media.models.playlists.IPlatformPlaylist
import com.futo.platformplayer.api.media.structures.AdhocPager
import com.futo.platformplayer.api.media.structures.IPager
import com.futo.platformplayer.constructs.Event1
import com.futo.platformplayer.images.GlideHelper.Companion.crossfade
import com.futo.platformplayer.logging.Logger
import com.futo.platformplayer.states.Album
import com.futo.platformplayer.states.Artist
import com.futo.platformplayer.states.ArtistOrdering
import com.futo.platformplayer.states.StateLibrary
import com.futo.platformplayer.stores.FragmentedStorage
import com.futo.platformplayer.stores.StringStorage
import com.futo.platformplayer.views.FeedStyle
import com.futo.platformplayer.views.LibraryTypeHeaderView
import com.futo.platformplayer.views.adapters.AnyAdapter
import com.futo.platformplayer.views.adapters.InsertedViewAdapterWithLoader
import com.futo.platformplayer.views.adapters.SubscriptionAdapter
import com.futo.platformplayer.views.adapters.viewholders.SelectablePlaylist
import com.futo.platformplayer.views.mobile.inflateMobileLayout
import com.futo.platformplayer.views.others.CreatorThumbnail
import com.futo.platformplayer.views.platform.PlatformIndicator

class LibraryArtistsFragment : MainFragment() {
    override val isMainView : Boolean = true;
    override val hasBottomBar: Boolean get() = true;

    private var _textMeta: TextView? = null;

    var view: FragView? = null;

    override fun onCreateMainView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val view = FragView(this, inflater);
        this.view = view;
        return view;
    }

    override fun onShown(parameter: Any?, isBack: Boolean) {
        super.onShown(parameter, isBack)
    }

    override fun onShownWithView(parameter: Any?, isBack: Boolean) {
        super.onShownWithView(parameter, isBack);
        view?.onShown();
    }

    override fun onDestroyMainView() {
        view = null;
        super.onDestroyMainView();
    }

    companion object {
        fun newInstance() = LibraryArtistsFragment().apply {}
    }

    class FragView : FeedView<LibraryArtistsFragment, Artist, Artist, IPager<Artist>, ArtistViewHolder> {
        override val feedStyle: FeedStyle = FeedStyle.THUMBNAIL; //R.layout.list_creator;

        val libraryTypeHeader: LibraryTypeHeaderView;

        constructor(fragment: LibraryArtistsFragment, inflater: LayoutInflater) : super(fragment, inflater) {
            libraryTypeHeader = LibraryTypeHeaderView(context);
            libraryTypeHeader.setSelectedType(LibraryTypeHeaderView.SelectedType.Artists);
            libraryTypeHeader.setMetadata("");

            libraryTypeHeader.onSelectedChanged.subscribe {
                when(it) {
                    LibraryTypeHeaderView.SelectedType.Albums -> fragment.navigate<LibraryAlbumsFragment>();
                    else -> {}
                }
            }

            _toolbarContentView.addView(libraryTypeHeader);
            disableRefreshLayout();
        }

        fun onShown() {
            reload();
        }


        override fun reload() {
            try {
                setLoading(true);
                val intialArtists = StateLibrary.instance.getArtists(ArtistOrdering.Alphabethic);
                Logger.i(TAG, "Initial album count: " + intialArtists.size);

                libraryTypeHeader.setMetadata(resources.getCountString(R.plurals.library_artist_count, R.string.no_artists, intialArtists.size));
                setPager(AdhocPager<Artist>({ listOf(); }, intialArtists));
            }
            finally {
                setLoading(false);
            }
        }

        override fun createAdapter(recyclerResults: RecyclerView, context: Context, dataset: ArrayList<Artist>): InsertedViewAdapterWithLoader<ArtistViewHolder> {
            return InsertedViewAdapterWithLoader(context, arrayListOf(), arrayListOf(),
                childCountGetter = { dataset.size },
                childViewHolderBinder = { viewHolder, position -> viewHolder.bind(dataset[position]); },
                childViewHolderFactory = { viewGroup, _ ->
                    val holder = ArtistViewHolder(viewGroup);
                    holder.onClick.subscribe { c ->
                        fragment.navigate<LibraryArtistFragment>(c)
                    };
                    return@InsertedViewAdapterWithLoader holder;
                }
            );
        }

        override fun updateSpanCount(){ }

        override fun createLayoutManager(recyclerResults: RecyclerView, context: Context): GridLayoutManager {
            val glmResults = GridLayoutManager(context, 1)

            _swipeRefresh.layoutParams = (_swipeRefresh.layoutParams as MarginLayoutParams?)?.apply {
                rightMargin = TypedValue.applyDimension(
                    TypedValue.COMPLEX_UNIT_DIP,
                    8.0f,
                    context.resources.displayMetrics
                ).toInt()
            }
            return glmResults
        }

        companion object {
            private const val TAG = "LibraryArtistsFragmentsView";
        }
    }

    class ArtistViewHolder(private val _viewGroup: ViewGroup) : AnyAdapter.AnyViewHolder<Artist>(
        _viewGroup.inflateMobileLayout(R.layout.list_artist, R.layout.list_artist_v2, attachToRoot = false)) {

        val onClick = Event1<Artist>();

        protected var _artist: Artist? = null;
        //protected val _imageThumbnail: ImageView
        protected val _textName: TextView
        protected val _textMetadata: TextView

        init {
            //_imageThumbnail = _view.findViewById(R.id.image_thumbnail);
            _textName = _view.findViewById(R.id.text_name);
            _textMetadata = _view.findViewById(R.id.text_metadata);

            _view.setOnClickListener { _artist?.let { onClick.emit(it) } };
        }

        override fun bind(artist: Artist) {
            _artist = artist;
            /*
            _imageThumbnail?.let {
                if (artist.thumbnail != null)
                    Glide.with(it)
                        .load(artist.thumbnail)
                        .placeholder(R.drawable.placeholder_channel_thumbnail)
                        .into(it)
                else
                    Glide.with(it).load(R.drawable.placeholder_channel_thumbnail).into(it);
            };
            */

            _textName.text = artist.name;

            val metaComps = listOf(
                artist.countTracks.takeIf { it >= 0 }?.let { _view.resources.getCountString(R.plurals.library_track_count, R.string.no_tracks, it) },
                artist.countAlbums.takeIf { it >= 0 }?.let { _view.resources.getCountString(R.plurals.library_album_count, R.string.no_albums, it) }
            ).filterNotNull();

            _textMetadata.text = metaComps.joinToString(", ");
        }

    }
}