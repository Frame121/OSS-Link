# What goes over the channel

The channel is `osslink:main` (custom payload / plugin message). Version 1. All numbers are big-endian; an *id* is the
16 bytes of a UUID. A frame is at most 32000 bytes, because old servers pass on no more than 32766 at once.

## From a phone to the server

| Byte | Name | Then |
|---|---|---|
| 1 | HELLO | version (1 byte), the phone's id, a signed note of at most 2048 bytes (may be empty) |
| 2 | TO | id of the phone it is for, sealed bytes |
| 3 | BYE | - |
| 4 | NEAR | the name (16 bytes) players close by know this phone as; without it: none |
| 5 | NOTE | the name of a phone close by, bytes |
| 6 | CALLS | the address by which the phone reaches the server (4 or 16 bytes, or none): asks whether it carries calls |

## From the server to a phone

| Byte | Name | Then |
|---|---|---|
| 1 | WELCOME | version, longest frame (int), bytes a second this phone may send (int) |
| 2 | FROM | id of the sender, sealed bytes |
| 3 | GONE | id: not here, not visible, left, or too much was sent |
| 4 | MOVED | the id that was asked for, the note of the phone that player really has |
| 5 | REFUSED | why (1 other version, 2 not allowed, 3 id taken), the server's version |
| 6 | NOTED | the sender's name, bytes |
| 7 | NOBODY | the name that was asked for |
| 8 | CALLS_BY | the answer to CALLS: a port (2 bytes; 0: no), then address, name and password for TURN over UDP, each after its length (1 byte) |

A phone's id is the player's Minecraft account. Servers without account checks give players other ids: whoever asks for
such an id gets MOVED with the note, in which that phone signed which id it really has. The player an id belongs to
always gets it, otherwise whoever came first keeps it.

## Between the phones (the sealed bytes; the server can't read them)

| Byte | Name | Then |
|---|---|---|
| 1 | KEY | a fresh X25519 public key (X.509, 44 bytes) |
| 2 | ANSWER | a fresh public key, and the one it answers |
| 3 | DATA | a counter (long, from 1), AES-256-GCM of: a flag byte (1: the slow lane, 2: more follows) and JSON in UTF-8 |
| 4 | END | - |

With *both* = the two public keys, the smaller one first: a sender's key is
`SHA-256("osslink-1" + shared secret + both + the sender's public key)`, the nonce is four zero bytes and the counter.
A counter that is not exactly the next one ends the link.

The phones then greet each other as they do peer to peer, and sign each other's random number to show who they are.
There the signature covers the certificates of both ends of the link. Here `"|osslink|" + hex(SHA-256(both))` stands in the
place of each: a server that put keys of its own in between would make the two sides sign different things, and the check
fails. The older signature without them is not accepted here.

**NOTE and NOTED are not sealed** (Air: who is close by, friend requests, the phone in somebody's hand). They are signed,
but the server could read them, as the signaling server can without OSS Link. A name is the first 16 bytes of the
SHA-256 of Air's own name; the bytes are its length (1 byte), the name in full, and the note.
