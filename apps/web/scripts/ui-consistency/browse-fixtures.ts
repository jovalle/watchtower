import { defer } from "@remix-run/node";
import { mediaDetailFixture } from "../../test/fixtures/media-detail";

const poster = "/__audit/poster.svg";
const title = "The extraordinarily long title of this illustrated example movie with a very long subtitle";
const item = { title, ratingKey:"42", guid:"plex://movie/42", type:"movie", year:"2024", posterUrl:poster, backdropUrl:poster, thumb:poster, imageUrl:poster, poster, userRating:8, score:8, genres:["Drama"], viewCount:0, details:{summary:"Synthetic summary", runtime:"2h"}, progress:42, isInWatchlist:false };
const show = {...item, type:"show", ratingKey:"44"};
const row = {title:"Recommendations", items:[{...item,key:"rec",href:"/app/media/movie/42"}]};
const starWars = {
  key: "star-wars", name: "Star Wars", backdropUrl: poster, inLibrary: 2, watched: 0, chronological: true,
  films: [
    { tmdbId: 1895, title: "Star Wars: Episode III – Revenge of the Sith", posterUrl: poster, releaseDate: "2005-05-19", ratingKey: null, detailsHref: "/app/media/movie/tmdb-1895", playHref: null, watched: false },
    { tmdbId: 330459, title: "Rogue One: A Star Wars Story", posterUrl: poster, releaseDate: "2016-12-16", ratingKey: "43", detailsHref: "/app/media/movie/43", playHref: "/app/watch/43", watched: false },
    { tmdbId: 11, title: "Star Wars: A New Hope", posterUrl: poster, releaseDate: "1977-05-25", ratingKey: "42", detailsHref: "/app/media/movie/42", playHref: "/app/watch/42", watched: false },
  ],
};
function franchise(request: Request) {
  const order = new URL(request.url).searchParams.get("order") === "release" ? "release" : "chronological";
  return { franchise: starWars, order, canRequest: true, error: null, retryable: false };
}
const blankHome = {billboardCandidates:[],continueWatching:[],recentlyAdded:[],nextRows:[],feedErrors:[]};
function delayed<T>(value:T,failed=false){return new Promise<T>((resolve,reject)=>setTimeout(()=>failed?reject(new Error("Fixture unavailable")):resolve(value),550));}
const home=(full:boolean,failed=false)=>()=>defer({...blankHome,...(full?{billboardCandidates:[{...item,logoUrl:poster},show],continueWatching:[item],recentlyAdded:[item,show],nextRows:[row]}:{}),logos:Promise.resolve({}),extraRows:delayed(full?[row]:[],failed),franchiseCards:Promise.resolve(full?[{key:starWars.key,name:starWars.name,backdropUrl:poster,inLibrary:starWars.inLibrary,total:starWars.films.length}]:[]),feedErrors:failed?["One feed could not be loaded."]:[]});
const rankedMovies = Array.from({ length: 10 }, (_, index) => ({
  ratingKey: String(42 + index),
  title: index === 9 ? title : `Trending Movie ${index + 1}`,
  posterUrl: poster,
  year: "2024",
}));
const rankedHome = (count: number) => () => defer({
  ...blankHome,
  logos: Promise.resolve({}),
  extraRows: Promise.resolve([]),
  trendingMovies: Promise.resolve(rankedMovies.slice(0, count)),
});
const lib={libraryKey:"1",currentFilters:{filter:"all",sort:"titleSort",sortDirection:"asc"},availableFilters:{genres:["Drama","Very Long Genre Name"],years:[2024]},page:1,pages:1,total:1,letters:{T:{page:1,ratingKey:"42"}},keys:["42"]};
const rows=[{title:"Trending",items:[{id:17,mediaType:"movie",title,releaseDate:"2024-01-01",mediaInfo:{status:5}}]}];
const search={q:"example",library:[item],discover:[{id:18,type:"show",title:"External series",releaseDate:"2024-01-01",posterUrl:poster}]};
function releases(request: Request) {
  const params = new URL(request.url).searchParams;
  const view = params.get("view") ?? "all";
  const region = params.get("region") ?? "CA";
  const query = params.get("q") ?? "";
  return { view, region, query, requestsEnabled: true, unavailable: false, items: [
    { title: { id: 17, type: "movie", title, posterUrl: poster, tmdbUrl: "https://www.themoviedb.org/movie/17" },
      kind: query ? "search" : "theatrical", date: "2026-12-22", days: 19,
      local: { ratingKey: "42", viewOffset: 42000 }, checkedLibrary: true },
    { title: { id: 18, type: "show", title: "External Series", posterUrl: poster, tmdbUrl: "https://www.themoviedb.org/tv/18" },
      kind: query ? "search" : "streaming", date: null, days: null, local: null, checkedLibrary: true,
      availability: { region, link: "https://www.themoviedb.org/tv/18/watch?locale=CA",
        providers: [{ id: 1, name: "Sample Service", offer: "flatrate", logoUrl: null }] } },
  ] };
}
const personWorks = [
  { key: "plex:movie:42", ratingKey: "42", title: "Example Film", type: "movie", year: 2024, roles: ["Lead", "Director"], tmdbId: null, posterUrl: poster, detailsHref: "/app/media/movie/42", playHref: "/app/watch/42" },
  { key: "plex:show:44", ratingKey: "44", title: "Example Series", type: "show", year: 2023, roles: ["Director"], tmdbId: null, posterUrl: poster, detailsHref: "/app/media/show/44", playHref: "/app/watch/series/44/play" },
];
const otherWorks = Array.from({ length: 15 }, (_, index) => ({
  key: `tmdb:${index + 72}`, ratingKey: null, title: index < 1 ? title : `External Work ${index + 1}`, type: "movie", year: 2022,
  roles: ["Cast"], tmdbId: index + 72, posterUrl: poster, detailsHref: `/app/media/movie/tmdb-${index + 72}`, playHref: null,
}));
const person = {
  name: "Example Actor", photoUrl: poster, biography: "A sample biography for testing the person page and its title grid.",
  library: personWorks, other: otherWorks, errors: [],
};
const playlist={ratingKey:"9",title:"Example Playlist",itemCount:4,thumb:poster,type:"playlist"};
const collection={...playlist,ratingKey:"10",title:"Example Collection",type:"collection"};
const wlItem={id:"plex-42",title,type:"movie",thumb:poster,year:2024,sources:["plex"],addedAt:{plex:1700000000},localRatingKey:"42",isLocal:true,rating:8};
const watchlist=(items:unknown[],isStale=false,failed=false)=>()=>defer({traktEnabled:true,imdbEnabled:true,watchlistData:delayed({items,counts:{plex:items.length,trakt:0,imdb:0,total:items.length},isStale,cachedAt:1700000000},failed)});
const moodTitles = [
  { ratingKey: "42", title: "A Long Walk Home", type: "movie", year: 2024, posterUrl: poster, detailsHref: "/app/media/movie/42" },
  { ratingKey: "43", title, type: "movie", year: 2018, posterUrl: poster, detailsHref: "/app/media/movie/43" },
];
function mood(request: Request) {
  const params = new URL(request.url).searchParams;
  const activeMood = params.get("mood") || "feel-good";
  const picking = params.get("pick") === "1";
  const selected = params.get("after") === "42" ? moodTitles[1] : moodTitles[0];
  const empty = activeMood === "crime-thriller";
  return {
    filters: { mood: activeMood, filter: params.get("filter") || "all", type: params.get("type") || "all" },
    matches: empty ? [] : moodTitles,
    picking,
    suggestion: picking && !empty ? {
      ...selected,
      backdropUrl: poster,
      summary: "Old friends return to their hometown for the annual festival and find unexpected reasons to stay.",
      playHref: `/app/watch/${selected.ratingKey}`,
      playLabel: "Resume",
    } : null,
    error: null,
  };
}
type Case={id:string,path:string,routeId:string,data:unknown};
const c=(route:string,path:string,id:string,data:unknown):Case=>({id,path,routeId:"routes/"+route,data});
export const cases:Case[]=[
  c("app.discover_.releases", "/app/discover/releases?region=CA", "releases", releases),
  c("app.discover_.boxoffice_.rules", "/app/discover/boxoffice/rules", "boxoffice-preview", {
    rule: { enabled: false, market: "US", currency: "USD", maxRank: 3, minimumGrossMinor: 100000000, is4k: true,
      rootId: "movies-uhd", profileId: "uhd", profileRevision: 2 },
    chart: { market: "US", currency: "USD", source: "Synthetic Weekend Chart", start: "2026-11-27", end: "2026-11-29", publishedAt: "2026-11-30T17:00:00Z" },
    rows: [
      { rank: 1, title, grossMinor: 2840000000, status: "eligible" },
      { rank: 2, title: "Blue Meridian", grossMinor: 1610000000, status: "in_library" },
      { rank: 3, title: "Quiet Coast", grossMinor: 920000000, status: "already_requested" },
    ],
    message: null,
  }),
  ...[["full",true,false],["fallback",false,false],["error",false,true]].map(([n,f,e])=>c("app._index","/app","home-"+n,home(!!f,!!e))),
  c("app._index", "/app", "home-trending-ranked", rankedHome(10)),
  c("app._index", "/app", "home-trending-short", rankedHome(2)),
  ...["movies","series"].flatMap(family=>[
    ["populated",{...lib,items:[family==="movies"?item:show]}],
    ["empty",{...lib,items:[],total:0,keys:[],letters:{}}],
    ["filtered-empty",{...lib,items:[],total:0,keys:[],letters:{},currentFilters:{...lib.currentFilters,genre:"Drama"}}],
    ["paged-rating",{...lib,items:[item],pages:3,total:100,currentFilters:{...lib.currentFilters,sort:"userRating"}}],
  ].map(([n,d])=>c("app.watch."+family,"/app/watch/"+family+(n==="filtered-empty"?"?genre=Drama":""),"library-"+family+"-"+n,d))),
  ...[["full",{items:[item],error:null}],["empty",{items:[],error:null}],["error",{items:[],error:"Could not load recent titles."}]].map(([n,d])=>c("app.watch.recent","/app/watch/recent","recent-"+n,d)),
  c("app.franchises.$key", "/app/franchises/star-wars", "franchise-chronological", franchise),
  c("app.franchises.$key", "/app/franchises/star-wars?order=release", "franchise-release", franchise),
  c("app.watch.mood", "/app/watch/mood", "mood-shortlist", mood),
  c("app.watch.mood", "/app/watch/mood?pick=1", "mood-suggestion", mood),
  c("app.watch.mood", "/app/watch/mood?mood=crime-thriller", "mood-empty", mood),
  ...[["full",{rows}],["empty",{rows:[{title:"Trending",items:[]}]}],["partial",{rows:[...rows,{title:"Popular",items:[],error:"Could not load Popular."}]}],["error",{rows:[],error:"Discover is unavailable."}]].map(([n,d])=>c("app.discover","/app/discover","discover-"+n,d)),
  ...[["idle",{q:"",library:[],discover:[]}],["results",search],["empty",{...search,library:[],discover:[]}],["partial",{...search,library:[],libraryError:true}],["error",{...search,library:[],discover:[],libraryError:true,discoverError:true}]].map(([n,d])=>c("app.search","/app/search"+(n==="idle"?"":"?q=example"),"search-"+n,d)),
  ...[["full",{playlists:[playlist],collections:[collection],errors:[]}],["empty",{playlists:[],collections:[],errors:[]}],["error",{playlists:[],collections:[],errors:["Could not load playlists."]}]].map(([n,d])=>c("app.stuff.lists","/app/stuff/lists","lists-"+n,d)),
  ...["playlist","collection"].flatMap(t=>[true,false].map(full=>c("app.lists_.$type.$ratingKey","/app/lists/"+t+"/9","listdetail-"+t+(full?"":"-empty"),{title,summary:"Local list summary",items:full?[item,show]:[],itemCount:full?2:0,listType:t}))),
  ...[["full",watchlist([wlItem])],["empty",watchlist([])],["stale",watchlist([wlItem],true)],["error",watchlist([],false,true)]].map(([n,d])=>c("app.stuff.watchlist","/app/stuff/watchlist","watchlist-"+n,d)),
  c("app.actor.$id", "/app/actor/plex%3A17?source=42", "actor-full", person),
  c("app.actor.$id", "/app/actor/plex%3A18?source=42&credit=director", "director-full", { ...person, name: "Example Director" }),
  c("app.actor.$id", "/app/actor/17", "actor-empty", { ...person, biography: null, photoUrl: null, library: [], other: [] }),
  c("app.actor.$id", "/app/actor/17", "actor-error", { ...person, biography: null, library: personWorks, other: [], errors: ["Biography or filmography is temporarily unavailable. Retry to load more information."] }),
  ...(["movie","show","season","episode"] as const).map(t=>c("app.media.$type.$ratingKey","/app/media/"+t+"/42","media-"+t,{...mediaDetailFixture(t),posterUrl:poster,backdropUrl:poster,cast:[{id:17,tag:"Example Actor",role:"Lead",href:"/app/actor/plex%3A17?source=42&audit=actor-full"}],directors:[{id:18,tag:"Example Director",href:"/app/actor/plex%3A18?source=42&credit=director&audit=director-full"}],viewOffset:50000,franchiseKey:t==="movie"?starWars.key:null})),
  c("app.media.$type.$ratingKey", "/app/media/movie/42", "media-ratings", {
    ...mediaDetailFixture("movie"), posterUrl: poster, backdropUrl: poster,
    externalRatings: { imdb: { rating: "8.3", votes: "200" }, rottenTomatoes: { rating: "79%" } },
    popcornmeter: { score: 0, url: "https://www.rottentomatoes.com/m/example_movie" },
  }),
  c("app.media.$type.$ratingKey","/app/media/movie/tmdb-17","external-long",{external:{id:17,title:"Extraordinary".repeat(10),type:"movie",year:"2024",overview:"Synthetic unbroken title",status:1,status4k:null,requestEnabled:true,error:null}}),
  ...[1,2,3,4,5,6,7,null].map(status=>c("app.media.$type.$ratingKey","/app/media/movie/tmdb-17","external-"+status,{external:{id:17,title,type:"movie",year:"2024",overview:"Example external title",status,status4k:null,requestEnabled:status!==null,error:status===null?"Could not fetch request status.":null}})),
  c("app.watch.$ratingKey","/app/watch/42","player-loading",{ratingKey:"42",type:"episode",title,streamUrl:"/__audit/no-video.mp4",posterUrl:poster,durationMs:420000,resumePositionSeconds:0,quality:{id:"original",label:"Original"},availableQualities:[{id:"original",label:"Original"}],playbackMethod:"direct_play",mediaInfo:{},audioTracks:[],subtitleTracks:[],markers:[],episodes:[{ratingKey:"42",title,index:1},{ratingKey:"43",title:"Next",index:2}],nextEpisode:{ratingKey:"43",title:"Next",label:"S1:E2"}}),
];
