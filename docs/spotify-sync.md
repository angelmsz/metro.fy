# Spotify playlist sync and library folders

## Review a linked playlist on Android

Open an imported playlist and choose **Review Spotify changes**. The preview lists songs to add
and remove, the number of reordered tracks, local songs to keep and any local edits in conflict.
**Keep local** dismisses the preview. **Apply changes** accepts the proposed Spotify order and
changes the local playlist. The separate Spotify editor can still write to Spotify.

If both lists already match, **Save for future comparisons** records the correspondence between
Spotify occurrences and local rows. This helps identify which copy of a repeated song was removed
later. Saving this reference leaves the songs, positions and modification date unchanged.

Only editable local playlists linked to a specific Spotify playlist by `importSourceId` can use
this review. The stored value consists of the provider prefix `spotify:` and the playlist URI.
Automatic sync can add songs to linked playlists. It leaves local order and removals for review.
Liked songs keep their existing separate import flow.

## How review protects local changes

- The client checks every page for GraphQL errors, incomplete results, repeated occurrences,
  inconsistent totals and unexpected playlist identifiers. Episodes, local files and malformed
  tracks prevent a full comparison.
- A Spotify URI and occurrence UID identify a track in the last saved comparison. The importer
  rejects ambiguous matches. Corrections for another playlist cannot authorize a deletion.
- New tracks use the existing YouTube Music matcher. A partial match or rate limit stops the
  operation. The app checks Spotify again after matching and before writing.
- The database transaction checks the local playlist ID, link, row IDs, song IDs, positions and
  import matches against the preview. A change requires a new preview. The transaction writes
  the songs, positions and import matches together. Settings store the verified occurrence
  references after the transaction succeeds.

## Folders

In the Metro.fy library, create a folder at the root or inside another folder. Use a playlist's
menu to move it to a folder or back to the root. Spotify account imports recreate folder paths
when the account supplies them. A manual move or rename takes precedence on subsequent imports.
Deleting a folder moves its playlists and subfolders up one level. The playlists remain in the
library.
