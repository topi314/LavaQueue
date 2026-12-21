# LavaQueue

A [Lavalink](https://github.com/lavalink-devs/Lavalink) plugin that adds a server-side queue to every player.
Tracks play one after another without the client sending a request between them, and the plugin keeps a history of played tracks.

## Installation

Every push to this repository is published as a snapshot named after its short commit hash.
To use one, add it to your Lavalink `application.yml`:

```yaml
lavalink:
  plugins:
    - dependency: "com.github.topi314.lavaqueue:lavaqueue-plugin:<commit hash>"
      snapshot: true
```

Or download the `LavaQueue.jar` artifact from a [Publish workflow](https://github.com/topi314/LavaQueue/actions/workflows/publish.yml) run and put the jar in Lavalink's `plugins` folder.

## Clients

- Go: [disgoorg/lavaqueue-plugin](https://github.com/disgoorg/lavaqueue-plugin) for [DisGoLink](https://github.com/disgoorg/disgolink)

## How it works

Each player gets its own queue. The queue is created together with the player and goes away when the player is destroyed or the session ends.
With [storage](#storage) set up, the queue is saved and comes back instead.

When a track ends with a reason that allows starting the next one (`finished` or `loadFailed`), the plugin:

1. adds the ended track to the history and drops the oldest ones above `historyLimit`
2. plays the next track depending on the [mode](#queue-mode)
3. sends a [`QueueEndEvent`](#queueendevent) if there is no next track

## Configuration

```yaml
plugins:
  lavaqueue:
    historyLimit: 100 # max tracks kept in the history, 0 for no limit
    storage:
      type: none # none, postgres or redis
      flushInterval: 1s # how often changed queues are saved
      ttl: 7d # saved queues not updated for this long are deleted, 0 to keep them forever
      postgres:
        url: "jdbc:postgresql://localhost:5432/lavaqueue"
        username: "lavaqueue"
        password: "..."
        maxPoolSize: 4
      redis:
        uri: "redis://localhost:6379/0" # use rediss:// for TLS, credentials go in the uri
        keyPrefix: "lavaqueue"
```

### Storage

Without storage, queues only live in memory and are lost when Lavalink stops or crashes.
With storage, the plugin saves every queue so it survives a restart, or a move to another Lavalink node that uses the same database.

- **What is saved:** the upcoming tracks, the history, the mode and the user data of the queue and its tracks.
  The track that is currently playing and its position are not saved, Lavalink doesn't keep those either.
- **How it's keyed:** by bot user id and guild id, not by session id, since a new session gets a new id.
- **When it's saved:** changed queues are written every `flushInterval`, so a crash can lose the last changes.
- **When it comes back:** when your client creates the player for that guild again, on any node using the same storage.
  The queue is there before you start playing, so continue playback like you normally would after a reconnect.
- **When it's deleted:** when your client destroys the player while its websocket is connected, or after `ttl` without changes.
  A closed websocket, a session that wasn't resumed in time or a stopped Lavalink keep the saved queue.

If a node that lost its queue to another node later destroys its player, the saved queue stays: only the session that saved it last can delete it.

Lavalink doesn't start if storage is set up and the database can't be reached.

#### Postgres

The plugin creates its `lavaqueue_queues` table on startup, so the user needs permission to create tables.
Expired queues are deleted once an hour.

#### Redis

Each queue is a hash at `<keyPrefix>:queue:<userId>:<guildId>`. Redis deletes expired queues by itself.

## API

All routes need the same `Authorization` header as the rest of the Lavalink API.
`{sessionId}` and `{guildId}` work the same as in Lavalink's player routes. If the player doesn't exist yet, it's created.

### Objects

#### Queue

| Field    | Type                                                    | Description                         |
|----------|---------------------------------------------------------|-------------------------------------|
| mode     | [Queue Mode](#queue-mode)                               | How the queue moves on              |
| tracks   | array of [Track](https://lavalink.dev/api/rest#track)   | The upcoming tracks                 |
| userData | object                                                  | Any data you want to keep with the queue |

#### Queue Mode

| Value          | Description                                         |
|----------------|-----------------------------------------------------|
| `normal`       | Plays the queue in order and stops at the end       |
| `repeat_track` | Plays the current track again                       |
| `repeat_queue` | Adds the ended track to the end of the queue        |

#### Queue Track

Used whenever you send tracks to the queue.

| Field     | Type    | Description                              |
|-----------|---------|------------------------------------------|
| encoded   | string  | The encoded track                        |
| userData? | object  | User data to attach to the track         |

#### Queue Update

All fields are optional. Fields you leave out stay unchanged.

| Field     | Type                               | Description                                  |
|-----------|------------------------------------|----------------------------------------------|
| mode?     | [Queue Mode](#queue-mode)          | The new mode                                 |
| tracks?   | array of [Queue Track](#queue-track) | Replaces all upcoming tracks               |
| userData? | object                             | Replaces the queue's user data               |

### Routes

Routes that start a track return that [Track](https://lavalink.dev/api/rest#track) with `200 OK`, or `204 No Content` if no track was started.

#### Queue

| Method   | Route                                                         | Body                                  | Description |
|----------|---------------------------------------------------------------|---------------------------------------|-------------|
| `GET`    | `/v4/sessions/{sessionId}/players/{guildId}/queue`            |                                       | Returns the [Queue](#queue) |
| `PATCH`  | `/v4/sessions/{sessionId}/players/{guildId}/queue`            | [Queue Update](#queue-update)         | Updates the queue. If `tracks` is set and nothing is playing, starts the first track |
| `DELETE` | `/v4/sessions/{sessionId}/players/{guildId}/queue`            |                                       | Removes all upcoming tracks |
| `POST`   | `/v4/sessions/{sessionId}/players/{guildId}/queue/next`       |                                       | Skips to the next track. `?count=n` skips `n` tracks. Returns `404` if there is no such track |
| `POST`   | `/v4/sessions/{sessionId}/players/{guildId}/queue/previous`   |                                       | Plays the previous track from the history. `?count=n` goes back `n` tracks. Returns `404` if there is no such track |
| `POST`   | `/v4/sessions/{sessionId}/players/{guildId}/queue/shuffle`    |                                       | Shuffles the upcoming tracks |

When `count` is larger than the number of tracks, `next` empties the queue and `previous` empties the history, and both return `404`.

#### Queue Tracks

| Method   | Route                                                              | Body                                    | Description |
|----------|--------------------------------------------------------------------|-----------------------------------------|-------------|
| `POST`   | `/v4/sessions/{sessionId}/players/{guildId}/queue/tracks`          | array of [Queue Track](#queue-track)    | Adds tracks to the end. If nothing is playing, starts the first one |
| `PUT`    | `/v4/sessions/{sessionId}/players/{guildId}/queue/tracks`          | array of [Queue Track](#queue-track)    | Replaces all upcoming tracks and starts the first one right away, even if something is playing |
| `GET`    | `/v4/sessions/{sessionId}/players/{guildId}/queue/tracks/{index}`  |                                         | Returns the [Track](https://lavalink.dev/api/rest#track) at `index`, or an empty response if there is none |
| `PUT`    | `/v4/sessions/{sessionId}/players/{guildId}/queue/tracks/{index}`  | [Queue Track](#queue-track)             | Replaces the track at `index` |
| `DELETE` | `/v4/sessions/{sessionId}/players/{guildId}/queue/{index}`         |                                         | Removes the track at `index`. `?amount=n` removes `n` tracks starting at `index` |
| `POST`   | `/v4/sessions/{sessionId}/players/{guildId}/queue/{index}/move`    |                                         | Inserts the track at `index` at `?position=n`. The track currently also stays at its old index |

Indexes start at `0`.

#### History

The history holds played tracks, oldest first.

| Method   | Route                                                           | Description |
|----------|-----------------------------------------------------------------|-------------|
| `GET`    | `/v4/sessions/{sessionId}/players/{guildId}/history`            | Returns all played tracks as an array of [Track](https://lavalink.dev/api/rest#track) |
| `GET`    | `/v4/sessions/{sessionId}/players/{guildId}/history/{index}`    | Returns the played track at `index`, or an empty response if there is none |
| `DELETE` | `/v4/sessions/{sessionId}/players/{guildId}/history`            | Clears the history |

### Events

Sent over the Lavalink websocket like any other event.

#### QueueEndEvent

Sent when a track ended, it was allowed to start the next one, and the queue had no next track.

| Field   | Type   | Description                 |
|---------|--------|-----------------------------|
| op      | string | Always `event`              |
| type    | string | Always `QueueEndEvent`      |
| guildId | string | The guild of the player     |

```json
{
  "op": "event",
  "type": "QueueEndEvent",
  "guildId": "817327181659111454"
}
```

## Example

Load some tracks with Lavalink's `/v4/loadtracks`, then hand them to the queue. Since nothing is playing yet, the first one starts:

```http
POST /v4/sessions/{sessionId}/players/{guildId}/queue/tracks
Authorization: youshallnotpass
Content-Type: application/json

[
  { "encoded": "QAAA...", "userData": { "requester": "123" } },
  { "encoded": "QAAA..." }
]
```

Repeat the whole queue:

```http
PATCH /v4/sessions/{sessionId}/players/{guildId}/queue
Authorization: youshallnotpass
Content-Type: application/json

{ "mode": "repeat_queue" }
```
