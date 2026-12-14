# Filmtipps

Film and series picks for you, worked out from your own ratings, each with where it streams in Germany. One calm
screen: a large picture of the focused title with why it was picked ("Weil dir Superbad gefallen hat") and the
services it is on, and one row of posters. Your own services (Netflix, Prime Video, YouTube, RTL+, Joyn by
default) are shown in white; others are shown too, since a pick only has to stream somewhere.

Only titles that stream (subscription, free or with ads) are picked; titles you can only rent or buy are left out.

![Filmtipps on a TV](screenshot.jpg)

## On the TV

| Key | Does |
|---|---|
| Left / Right | Move along the row; the picture, the reason and the services follow |
| OK | The title's panel: open it in a streaming app you have, rate it, watchlist, not for me |
| Up | The two pills: **Alle Dienste / Nur meine Dienste**, and **Aktualisieren** |
| Menu | Switch between all services and only yours |
| Back | Closes the panel, then the app |

A rating takes 1 to 11 (11 for the very best, as in the sheet it came from). Rated, dropped and "not for me" titles
are never picked again, and each rating re-sorts the row at once, without going online. The app refreshes from TMDB
when it opens and the last refresh is over 12 hours old, or with **Aktualisieren**.

OK on a service opens that TV app on its start screen, with a note of the title to search for: TMDB knows which
services carry a title, not their app links.

## How it picks

Two signals, mixed:

1. **Neighbours.** Every title you liked votes for TMDB's "recommendations" and "similar" titles of it, more for the
   top of those lists and more the higher you rated it. Titles you disliked vote against theirs.
2. **Your taste profile.** Genres, keywords, cast, directors and writers, film series and decades of your rated
   titles, each weighted by your rating and by how rare it is among them (a comedy fan learns little from
   "Comedy"). Each candidate scores by how much of that profile it carries.

Then a little for TMDB's own rating, a bonus for titles on your watchlist (marked with a small dot) and for your own
services. `app/src/main/java/com/gathin/filmtipps/Recommender.java` has the weights.

## Install

You need a free TMDB account and its API key: themoviedb.org, Settings, API (either the "API key" or the longer
"API Read Access Token" works). Then, with the TV's network debugging on:

```bash
TV_HOST=<tv ip> addons/filmtipps/build-and-install.sh
TV_HOST=<tv ip> addons/filmtipps/setup.sh --key YOUR_TMDB_KEY my-films.csv
```

The film list is CSV with a header row; only `title` is needed. `filme.example.csv` shows the form:

| Column | What |
|---|---|
| `title` | As on TMDB, English or German |
| `year` | Helps to find the right one |
| `type` | `movie` (default) or `tv` |
| `status` | `gesehen` (default), `watchlist`, `abgebrochen` (dropped) or `nein` (not for me) |
| `rating` | 1 to 10, 11 for the very best; empty for unrated |
| `tmdb_id` | Filled in by the app; leave empty |

A spreadsheet can save this as CSV. Running `setup.sh` with a list again folds it in: titles in both take the
file's status and rating, titles you rated on the TV stay. To get the list back with the TV's ratings:

```bash
TV_HOST=<tv ip> addons/filmtipps/setup.sh --export my-films.csv
TV_HOST=<tv ip> addons/filmtipps/setup.sh --services "Netflix,Prime Video,RTL+,Joyn,YouTube,Disney+"
```

Name your own list `filme.csv` in this folder if you like: `.gitignore` keeps it (and `export.csv`) out of git.

## For a launcher's Home rows

A read-only content provider gives the picks to a launcher, filtered by service, with pictures it can show without
going online. The contract is at the top of
[`PicksProvider.java`](app/src/main/java/com/gathin/filmtipps/PicksProvider.java):
`content://com.gathin.filmtipps.picks/picks?package=com.netflix.ninja&limit=4` for "Für dich bei Netflix",
`content://com.gathin.filmtipps.picks/picks?limit=5` for everything. It holds only what Home shows anyway: no key,
no ratings.

## Permissions

- `INTERNET`: TMDB's API (`api.themoviedb.org`) and image server (`image.tmdb.org`), over HTTPS, only while the app
  is open. The requests carry your TMDB key and the titles from your list; nothing else is sent: no account, no
  device id, no analytics.
- No background service and no start at boot. The `<queries>` entry lets the app see which streaming apps are
  installed, so OK can open them.
- The key and your list stay in the app's own storage. `FilesProvider` lets only the adb shell write or read them
  (it asks for `WRITE_SECURE_SETTINGS`, which ordinary apps can't hold).

## Credits

This product uses the TMDB API but is not endorsed or certified by TMDB. Where-to-watch data by JustWatch, through
TMDB. Your own art: the icon and banner are drawn in `res/drawable`.
