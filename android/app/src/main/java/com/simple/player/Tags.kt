package com.simple.player

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

// Tag reading and writing for MP3 (ID3v2), FLAC and M4A, with no Android classes.
// Writing never touches the source file: rewriteTags() builds a new copy and checks it.

class TagException(message: String) : Exception(message)

class Picture(val mime: String, val data: ByteArray)

/** empty strings mean "not in the file" */
data class Tags(
    val title: String = "", val artist: String = "", val album: String = "", val albumArtist: String = "",
    val year: String = "", val genre: String = "", val track: String = "", val lyrics: String = "",
    val picture: Picture? = null
)

/** null keeps what the file has, an empty string removes the field */
data class TagEdit(
    val title: String? = null, val artist: String? = null, val album: String? = null, val albumArtist: String? = null,
    val year: String? = null, val genre: String? = null, val track: String? = null, val lyrics: String? = null,
    val picture: Picture? = null, val removePicture: Boolean = false
) {
    val isEmpty get() = listOf(title, artist, album, albumArtist, year, genre, track, lyrics).all { it == null } && picture == null && !removePicture
}

enum class AudioFormat { MP3, FLAC, MP4 }

private val LATIN = Charsets.ISO_8859_1
private const val MAX_TAG = 64 * 1024 * 1024

private fun FileChannel.bytes(at: Long, count: Int): ByteArray {
    if (count < 0 || at < 0 || at + count > size()) throw TagException("The file is cut short or damaged")
    val out = ByteBuffer.allocate(count)
    while (out.hasRemaining()) if (read(out, at + out.position()) < 0) throw TagException("The file is cut short")
    return out.array()
}

private fun FileChannel.copy(from: Long, to: Long, out: FileChannel) {
    var at = from
    while (at < to) {
        val n = transferTo(at, to - at, out)
        if (n <= 0) throw TagException("Could not copy the audio")
        at += n
    }
}

private fun FileChannel.put(bytes: ByteArray) {
    val b = ByteBuffer.wrap(bytes)
    while (b.hasRemaining()) write(b)
}

private fun ByteArray.int(at: Int): Int {
    if (at + 4 > size) throw TagException("Damaged tag")
    return (u(at) shl 24) or (u(at + 1) shl 16) or (u(at + 2) shl 8) or u(at + 3)
}

private fun ByteArray.u(at: Int) = this[at].toInt() and 255
private fun ByteArray.long(at: Int) = (int(at).toLong() shl 32) or (int(at + 4).toLong() and 0xFFFFFFFFL)
private fun be(value: Int) = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())
private fun le(value: Int) = byteArrayOf(value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte())
private fun bytes(vararg parts: ByteArray): ByteArray {
    val out = ByteArrayOutputStream()
    parts.forEach { out.write(it) }
    return out.toByteArray()
}

private fun id3Size(head: ByteArray): Long {
    if (head.size < 10 || String(head, 0, 3, LATIN) != "ID3") return 0
    val major = head.u(3)
    val footer = if (major == 4 && head.u(5) and 0x10 != 0) 10 else 0
    return 10L + syncsafe(head, 6) + footer
}

private fun syncsafe(b: ByteArray, at: Int) = (b.u(at) shl 21) or (b.u(at + 1) shl 14) or (b.u(at + 2) shl 7) or b.u(at + 3)
private fun toSyncsafe(v: Int) = byteArrayOf((v ushr 21 and 127).toByte(), (v ushr 14 and 127).toByte(), (v ushr 7 and 127).toByte(), (v and 127).toByte())

fun formatOf(file: FileChannel): AudioFormat? {
    if (file.size() < 16) return null
    var head = file.bytes(0, 12)
    val id3 = id3Size(head)
    if (String(head, 4, 4, LATIN) == "ftyp") return AudioFormat.MP4
    if (id3 > 0) {
        if (id3 + 4 <= file.size() && String(file.bytes(id3, 4), LATIN) == "fLaC") return AudioFormat.FLAC
        return AudioFormat.MP3
    }
    if (String(head, 0, 4, LATIN) == "fLaC") return AudioFormat.FLAC
    // an MPEG audio frame header; layer 0 would be raw AAC, which we leave alone
    if (head.u(0) == 0xFF && head.u(1) and 0xE0 == 0xE0 && head.u(1) and 0x06 != 0) return AudioFormat.MP3
    return null
}

fun readTags(file: File): Tags = FileInputStream(file).use { readTags(it.channel) }

fun readTags(file: FileChannel): Tags = when (formatOf(file)) {
    AudioFormat.MP3 -> Mp3.read(file)
    AudioFormat.FLAC -> Flac.read(file)
    AudioFormat.MP4 -> Mp4.read(file)
    null -> throw TagException("Only MP3, FLAC and M4A files can be read")
}

/** a new copy of [source] with [edit] applied, written to [target] */
fun writeTags(source: File, target: File, edit: TagEdit) {
    val clean = edit.cleaned()
    clean.picture?.let { if (it.mime != "image/jpeg" && it.mime != "image/png") throw TagException("The cover must be JPEG or PNG") }
    FileInputStream(source).use { input ->
        FileOutputStream(target).use { output ->
            val src = input.channel
            when (formatOf(src)) {
                AudioFormat.MP3 -> Mp3.write(src, output.channel, clean)
                AudioFormat.FLAC -> Flac.write(src, output.channel, clean)
                AudioFormat.MP4 -> Mp4.write(src, output.channel, clean)
                null -> throw TagException("Only MP3, FLAC and M4A files can be edited")
            }
            output.fd.sync()
        }
    }
}

private fun TagEdit.cleaned(): TagEdit {
    fun c(s: String?) = s?.replace("\u0000", "")?.trim()
    return copy(title = c(title), artist = c(artist), album = c(album), albumArtist = c(albumArtist), year = c(year),
        genre = c(genre), track = c(track), lyrics = lyrics?.replace("\u0000", "")?.trim())
}

/** writes the copy and proves it: same audio, and every field is what was asked for. Deletes the copy on failure. */
fun rewriteTags(source: File, target: File, edit: TagEdit) {
    try {
        writeTags(source, target, edit)
        verifyTags(source, target, edit)
    } catch (e: Throwable) {
        target.delete()
        throw e
    }
}

fun verifyTags(source: File, target: File, edit: TagEdit) {
    val old = readTags(source)
    val new = readTags(target)
    val e = edit.cleaned()
    val mp4 = FileInputStream(source).use { formatOf(it.channel) } == AudioFormat.MP4
    fun check(name: String, before: String, wanted: String?, after: String) {
        var expected = wanted ?: before
        if (mp4 && name == "track" && wanted != null) expected = Mp4.trackText(wanted)
        if (expected.trim() != after.trim()) throw TagException("Check failed: $name was not saved correctly")
    }
    check("title", old.title, e.title, new.title)
    check("artist", old.artist, e.artist, new.artist)
    check("album", old.album, e.album, new.album)
    check("album artist", old.albumArtist, e.albumArtist, new.albumArtist)
    check("year", old.year, e.year, new.year)
    check("genre", old.genre, e.genre, new.genre)
    check("track", old.track, e.track, new.track)
    check("lyrics", old.lyrics, e.lyrics, new.lyrics)
    val cover = if (e.removePicture) null else e.picture ?: old.picture
    if (!(cover?.data ?: ByteArray(0)).contentEquals(new.picture?.data ?: ByteArray(0))) throw TagException("Check failed: the cover was not saved correctly")
    if (!audioDigest(source).contentEquals(audioDigest(target))) throw TagException("Check failed: the audio would change")
    if (mp4) Mp4.checkOffsets(source, target)
}

fun fileDigest(file: File): ByteArray = FileInputStream(file).use { digest(it.channel, listOf(0L to it.channel.size())) }

/** SHA-256 of the sound data only, without any tags */
fun audioDigest(file: File): ByteArray = FileInputStream(file).use {
    val c = it.channel
    digest(c, when (formatOf(c)) {
        AudioFormat.MP3 -> listOf(Mp3.audio(c))
        AudioFormat.FLAC -> listOf(Flac.parse(c).audio to c.size())
        AudioFormat.MP4 -> Mp4.media(c)
        null -> throw TagException("Unknown format")
    })
}

private fun digest(c: FileChannel, ranges: List<Pair<Long, Long>>): ByteArray {
    val sha = MessageDigest.getInstance("SHA-256")
    val buffer = ByteBuffer.allocate(64 * 1024)
    ranges.forEach { (from, to) ->
        var at = from
        while (at < to) {
            buffer.clear()
            buffer.limit(minOf(buffer.capacity().toLong(), to - at).toInt())
            val n = c.read(buffer, at)
            if (n <= 0) throw TagException("The file is cut short")
            sha.update(buffer.array(), 0, n)
            at += n
        }
    }
    return sha.digest()
}

// ---------------------------------------------------------------- MP3

private val genres = ("Blues,Classic Rock,Country,Dance,Disco,Funk,Grunge,Hip-Hop,Jazz,Metal,New Age,Oldies,Other,Pop,R&B,Rap,Reggae,Rock,Techno,Industrial," +
    "Alternative,Ska,Death Metal,Pranks,Soundtrack,Euro-Techno,Ambient,Trip-Hop,Vocal,Jazz+Funk,Fusion,Trance,Classical,Instrumental,Acid,House,Game,Sound Clip," +
    "Gospel,Noise,AlternRock,Bass,Soul,Punk,Space,Meditative,Instrumental Pop,Instrumental Rock,Ethnic,Gothic,Darkwave,Techno-Industrial,Electronic,Pop-Folk," +
    "Eurodance,Dream,Southern Rock,Comedy,Cult,Gangsta,Top 40,Christian Rap,Pop/Funk,Jungle,Native American,Cabaret,New Wave,Psychedelic,Rave,Showtunes,Trailer," +
    "Lo-Fi,Tribal,Acid Punk,Acid Jazz,Polka,Retro,Musical,Rock & Roll,Hard Rock").split(",")

private object Mp3 {
    class Frame(val id: String, val flags: Int, val data: ByteArray)
    class Tag(val major: Int, val frames: List<Frame>, val end: Long)

    private val textIds = listOf("TIT2", "TPE1", "TALB", "TPE2", "TCON", "TRCK")

    /** ID3v2.2 names; a tag with anything else is refused rather than silently losing it */
    private val old = ("TT1:TIT1 TT2:TIT2 TT3:TIT3 TP1:TPE1 TP2:TPE2 TP3:TPE3 TP4:TPE4 TCM:TCOM TXT:TEXT TLA:TLAN TCO:TCON TAL:TALB TPA:TPOS TRK:TRCK " +
        "TRC:TSRC TYE:TYER TDA:TDAT TIM:TIME TRD:TRDA TMT:TMED TFT:TFLT TBP:TBPM TCR:TCOP TPB:TPUB TEN:TENC TSS:TSSE TOF:TOFN TLE:TLEN TSI:TSIZ " +
        "TDY:TDLY TKE:TKEY TOT:TOAL TOA:TOPE TOL:TOLY TOR:TORY TXX:TXXX TCP:TCMP TST:TSOT TSA:TSOA TSP:TSOP TS2:TSO2 TSC:TSOC " +
        "COM:COMM ULT:USLT PIC:APIC UFI:UFID CNT:PCNT POP:POPM WAF:WOAF WAR:WOAR WAS:WOAS WCM:WCOM WCP:WCOP WPB:WPUB WXX:WXXX MCI:MCDI")
        .split(" ").associate { it.substringBefore(':') to it.substringAfter(':') }

    private fun unsync(b: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(b.size)
        var i = 0
        while (i < b.size) {
            out.write(b.u(i))
            if (b.u(i) == 0xFF && i + 1 < b.size && b[i + 1] == 0.toByte()) i++
            i++
        }
        return out.toByteArray()
    }

    private fun validId(b: ByteArray, at: Int, length: Int) =
        at + length <= b.size && (at until at + length).all { b[it].toInt().toChar().let { c -> c in 'A'..'Z' || c in '0'..'9' } }

    fun tag(file: FileChannel): Tag? {
        if (file.size() < 10) return null
        val head = file.bytes(0, 10)
        val end = id3Size(head)
        if (end == 0L) return null
        val major = head.u(3)
        val flags = head.u(5)
        if (major !in 2..4) throw TagException("Unsupported ID3 version")
        if (end > file.size() || end > MAX_TAG) throw TagException("Damaged tag")
        var body = file.bytes(10, syncsafe(head, 6))
        if (major < 4 && flags and 0x80 != 0) body = unsync(body)
        var at = 0
        if (major > 2 && flags and 0x40 != 0) at = if (major == 3) body.int(0) + 4 else syncsafe(body, 0)
        val idLength = if (major == 2) 3 else 4
        val headerLength = if (major == 2) 6 else 10
        val frames = mutableListOf<Frame>()
        while (at >= 0 && at + headerLength <= body.size && body[at] != 0.toByte()) {
            if (!validId(body, at, idLength)) throw TagException("This file's tag is damaged, so it is left untouched")
            val id = String(body, at, idLength, LATIN)
            val start = at + headerLength
            val length = when (major) {
                2 -> (body.u(at + 3) shl 16) or (body.u(at + 4) shl 8) or body.u(at + 5)
                3 -> body.int(at + 4)
                else -> {
                    val safe = syncsafe(body, at + 4)
                    val plain = body.int(at + 4)
                    fun lands(n: Int): Boolean {
                        val next = start + n
                        return n >= 0 && next <= body.size && (next + headerLength > body.size || body[next] == 0.toByte() || validId(body, next, 4))
                    }
                    // some programs wrote plain sizes into 2.4 tags
                    if ((0..3).any { body.u(at + 4 + it) > 127 } || (!lands(safe) && lands(plain))) plain else safe
                }
            }
            if (length < 0 || length > body.size - start) throw TagException("This file's tag is damaged, so it is left untouched")
            var data = body.copyOfRange(start, start + length)
            var frameFlags = if (major == 2) 0 else (body.u(at + 8) shl 8) or body.u(at + 9)
            if (major == 4 && (frameFlags and 0x02 != 0 || flags and 0x80 != 0)) {
                data = unsync(data)
                frameFlags = frameFlags and 0x02.inv()
            }
            frames += Frame(id, frameFlags, data)
            at = start + length
        }
        return Tag(major, frames, end)
    }

    private fun upgrade(tag: Tag): Tag {
        if (tag.major != 2) return tag
        return Tag(3, tag.frames.map { f ->
            val id = old[f.id] ?: throw TagException("This file has an old tag that cannot be converted safely (${f.id})")
            var data = f.data
            if (f.id == "PIC" && data.size > 5) {
                val mime = if (String(data, 1, 3, LATIN).equals("PNG", true)) "image/png" else "image/jpeg"
                data = bytes(data.copyOfRange(0, 1), mime.toByteArray(LATIN), byteArrayOf(0), data.copyOfRange(4, data.size))
            }
            Frame(id, 0, data)
        }, tag.end)
    }

    private fun hasV1(file: FileChannel) = file.size() >= 128 && String(file.bytes(file.size() - 128, 3), LATIN) == "TAG"

    fun audio(file: FileChannel): Pair<Long, Long> {
        val start = tag(file)?.end ?: 0L
        val end = if (hasV1(file) && file.size() - 128 >= start) file.size() - 128 else file.size()
        return start to end
    }

    private fun decode(encoding: Int, b: ByteArray): String = when (encoding) {
        1 -> String(b, Charsets.UTF_16)
        2 -> String(b, Charsets.UTF_16BE)
        3 -> String(b, Charsets.UTF_8)
        // many taggers put UTF-8 where Latin-1 is declared; prefer it when the bytes are valid UTF-8
        else -> String(b, Charsets.UTF_8).let { if ('\uFFFD' in it) String(b, LATIN) else it }
    }

    /** index of the terminator of a string starting at [from], or the end */
    private fun terminator(b: ByteArray, from: Int, encoding: Int): Int {
        val wide = encoding == 1 || encoding == 2
        var i = from
        while (i < b.size) {
            if (b[i] == 0.toByte() && (!wide || (i + 1 < b.size && b[i + 1] == 0.toByte()))) return i
            i += if (wide) 2 else 1
        }
        return b.size
    }

    private fun body(f: Frame, major: Int): ByteArray? {
        val packed = if (major == 4) 0x000C else 0x00C0
        if (f.flags and packed != 0) return null
        var skip = 0
        if (major == 4) {
            if (f.flags and 0x40 != 0) skip += 1
            if (f.flags and 0x01 != 0) skip += 4
        } else if (f.flags and 0x20 != 0) skip = 1
        return if (skip > f.data.size) null else f.data.copyOfRange(skip, f.data.size)
    }

    private fun text(tag: Tag, id: String): String {
        val f = tag.frames.firstOrNull { it.id == id } ?: return ""
        val data = body(f, tag.major) ?: return ""
        if (data.isEmpty()) return ""
        return decode(data.u(0), data.copyOfRange(1, data.size)).split('\u0000')
            .map { it.removePrefix("\uFEFF") }.filter { it.isNotEmpty() }.joinToString("; ")
    }

    private fun lyrics(tag: Tag): String {
        val f = tag.frames.firstOrNull { it.id == "USLT" } ?: return ""
        val data = body(f, tag.major) ?: return ""
        if (data.size < 5) return ""
        val encoding = data.u(0)
        val end = terminator(data, 4, encoding)
        val start = minOf(data.size, end + if (encoding == 1 || encoding == 2) 2 else 1)
        return decode(encoding, data.copyOfRange(start, data.size)).removePrefix("\uFEFF").trimEnd('\u0000')
    }

    private fun picture(tag: Tag): Picture? {
        val pictures = tag.frames.filter { it.id == "APIC" }.mapNotNull { f ->
            val data = body(f, tag.major) ?: return@mapNotNull null
            if (data.size < 4) return@mapNotNull null
            val encoding = data.u(0)
            val mimeEnd = terminator(data, 1, 0)
            if (mimeEnd + 2 > data.size) return@mapNotNull null
            val type = data.u(mimeEnd + 1)
            val descEnd = terminator(data, mimeEnd + 2, encoding)
            val start = minOf(data.size, descEnd + if (encoding == 1 || encoding == 2) 2 else 1)
            type to Picture(String(data, 1, mimeEnd - 1, LATIN), data.copyOfRange(start, data.size))
        }
        return (pictures.firstOrNull { it.first == 3 } ?: pictures.firstOrNull())?.second
    }

    private fun genre(raw: String): String {
        val m = Regex("""^\((\d+)\)(.*)$|^(\d+)$""").find(raw) ?: return raw
        val rest = m.groupValues[2]
        if (rest.isNotEmpty()) return rest
        return genres.getOrNull(m.groupValues[1].ifEmpty { m.groupValues[3] }.toIntOrNull() ?: -1) ?: raw
    }

    private fun v1(file: FileChannel): Tags {
        if (!hasV1(file)) return Tags()
        val b = file.bytes(file.size() - 128, 128)
        fun field(from: Int, length: Int) = decode(0, b.copyOfRange(from, from + length)).substringBefore('\u0000').trim()
        val track = if (b[125] == 0.toByte() && b[126] != 0.toByte()) "${b.u(126)}" else ""
        return Tags(title = field(3, 30), artist = field(33, 30), album = field(63, 30), year = field(93, 4),
            genre = genres.getOrNull(b.u(127)).orEmpty(), track = track)
    }

    fun read(file: FileChannel): Tags {
        val first = v1(file)
        val tag = tag(file)?.let(::upgrade) ?: return first
        return Tags(
            title = text(tag, "TIT2").ifEmpty { first.title }, artist = text(tag, "TPE1").ifEmpty { first.artist },
            album = text(tag, "TALB").ifEmpty { first.album }, albumArtist = text(tag, "TPE2"),
            year = text(tag, "TDRC").ifEmpty { text(tag, "TYER") }.ifEmpty { first.year },
            genre = genre(text(tag, "TCON")).ifEmpty { first.genre }, track = text(tag, "TRCK").ifEmpty { first.track },
            lyrics = lyrics(tag), picture = picture(tag))
    }

    private fun encoding(major: Int, vararg texts: String) =
        if (major == 4) 3 else if (texts.all { s -> s.all { it.code < 128 } }) 0 else 1

    private fun encode(encoding: Int, s: String, terminate: Boolean = false): ByteArray {
        val body = when (encoding) {
            1 -> bytes(byteArrayOf(-1, -2), s.toByteArray(Charsets.UTF_16LE))
            3 -> s.toByteArray(Charsets.UTF_8)
            else -> s.toByteArray(LATIN)
        }
        return if (terminate) bytes(body, ByteArray(if (encoding == 1) 2 else 1)) else body
    }

    private fun textFrame(major: Int, id: String, value: String): Frame {
        val e = encoding(major, value)
        return Frame(id, 0, bytes(byteArrayOf(e.toByte()), encode(e, value)))
    }

    fun write(source: FileChannel, out: FileChannel, edit: TagEdit) {
        val parsed = tag(source)?.let(::upgrade)
        val major = parsed?.major ?: 3
        val frames = parsed?.frames.orEmpty().toMutableList()
        val (start, end) = audio(source)
        val wanted = listOf(edit.title, edit.artist, edit.album, edit.albumArtist, edit.genre, edit.track)

        // the old ID3v1 tag is dropped, so first keep whatever only it knows
        val first = v1(source)
        val fallback = listOf(first.title, first.artist, first.album, "", first.genre, first.track)
        textIds.forEachIndexed { i, id ->
            val value = wanted[i]
            if (value != null) {
                frames.removeAll { it.id == id }
                if (value.isNotEmpty()) frames += textFrame(major, id, value)
            } else if (fallback[i].isNotEmpty() && frames.none { it.id == id }) frames += textFrame(major, id, fallback[i])
        }
        val yearId = if (major == 4) "TDRC" else "TYER"
        if (edit.year != null) {
            frames.removeAll { it.id == "TYER" || it.id == "TDRC" }
            if (edit.year.isNotEmpty()) frames += textFrame(major, yearId, edit.year)
        } else if (first.year.isNotEmpty() && frames.none { it.id == "TYER" || it.id == "TDRC" }) frames += textFrame(major, yearId, first.year)

        if (edit.lyrics != null) {
            frames.removeAll { it.id == "USLT" }
            if (edit.lyrics.isNotEmpty()) {
                val e = encoding(major, edit.lyrics)
                frames += Frame("USLT", 0, bytes(byteArrayOf(e.toByte()), "und".toByteArray(LATIN), encode(e, "", true), encode(e, edit.lyrics)))
            }
        }
        if (edit.picture != null || edit.removePicture) {
            frames.removeAll { it.id == "APIC" }
            edit.picture?.takeIf { !edit.removePicture }?.let {
                frames += Frame("APIC", 0, bytes(byteArrayOf(0), it.mime.toByteArray(LATIN), byteArrayOf(0, 3, 0), it.data))
            }
        }

        val body = ByteArrayOutputStream()
        frames.forEach { f ->
            body.write(f.id.toByteArray(LATIN))
            body.write(if (major == 4) toSyncsafe(f.data.size) else be(f.data.size))
            body.write(f.flags ushr 8)
            body.write(f.flags and 255)
            body.write(f.data)
        }
        body.write(ByteArray(1024))
        if (body.size() >= 1 shl 28) throw TagException("The tag would be too large")
        out.put(bytes("ID3".toByteArray(LATIN), byteArrayOf(major.toByte(), 0, 0), toSyncsafe(body.size()), body.toByteArray()))
        source.copy(start, end, out)
    }
}

// ---------------------------------------------------------------- FLAC

private object Flac {
    class Block(val type: Int, val data: ByteArray)
    class Parsed(val start: Long, val blocks: List<Block>, val audio: Long)

    fun parse(file: FileChannel): Parsed {
        val start = id3Size(file.bytes(0, 10))
        if (String(file.bytes(start, 4), LATIN) != "fLaC") throw TagException("Not a FLAC file")
        var at = start + 4
        val blocks = mutableListOf<Block>()
        var total = 0L
        while (true) {
            val head = file.bytes(at, 4)
            val length = (head.u(1) shl 16) or (head.u(2) shl 8) or head.u(3)
            total += length
            if (total > MAX_TAG || head.u(0) and 127 == 127) throw TagException("Damaged FLAC file")
            blocks += Block(head.u(0) and 127, file.bytes(at + 4, length))
            at += 4 + length
            if (head.u(0) and 128 != 0) break
        }
        if (blocks.first().type != 0) throw TagException("Damaged FLAC file")
        return Parsed(start, blocks, at)
    }

    private fun comments(block: Block?): Pair<ByteArray, List<String>> {
        if (block == null) return "Plainsong".toByteArray() to emptyList()
        val b = block.data
        var at = 0
        fun next(): ByteArray {
            if (at + 4 > b.size) throw TagException("Damaged comments")
            val n = Integer.reverseBytes(b.int(at))
            at += 4
            if (n < 0 || n > b.size - at) throw TagException("Damaged comments")
            return b.copyOfRange(at, at + n).also { at += n }
        }
        val vendor = next()
        if (at + 4 > b.size) throw TagException("Damaged comments")
        val count = Integer.reverseBytes(b.int(at))
        at += 4
        val list = mutableListOf<String>()
        repeat(count) { list += String(next(), Charsets.UTF_8) }
        return vendor to list
    }

    private fun picture(b: ByteArray): Pair<Int, Picture> {
        var at = 4
        fun next(): ByteArray {
            val n = b.int(at)
            at += 4
            if (n < 0 || n > b.size - at) throw TagException("Damaged cover")
            return b.copyOfRange(at, at + n).also { at += n }
        }
        val mime = String(next(), LATIN)
        next()
        at += 16
        return b.int(0) to Picture(mime, next())
    }

    fun read(file: FileChannel): Tags {
        val parsed = parse(file)
        val list = comments(parsed.blocks.firstOrNull { it.type == 4 }).second
        fun get(vararg keys: String): String {
            for (key in keys) {
                val found = list.filter { it.substringBefore('=').equals(key, true) }.map { it.substringAfter('=', "") }.filter { it.isNotEmpty() }
                if (found.isNotEmpty()) return found.joinToString("; ")
            }
            return ""
        }
        val pictures = parsed.blocks.filter { it.type == 6 }.mapNotNull { runCatching { picture(it.data) }.getOrNull() }
        return Tags(title = get("TITLE"), artist = get("ARTIST"), album = get("ALBUM"), albumArtist = get("ALBUMARTIST", "ALBUM ARTIST"),
            year = get("DATE", "YEAR"), genre = get("GENRE"), track = get("TRACKNUMBER"), lyrics = get("LYRICS", "UNSYNCEDLYRICS"),
            picture = (pictures.firstOrNull { it.first == 3 } ?: pictures.firstOrNull())?.second)
    }

    fun write(source: FileChannel, out: FileChannel, edit: TagEdit) {
        val parsed = parse(source)
        val (vendor, existing) = comments(parsed.blocks.firstOrNull { it.type == 4 })
        val list = existing.toMutableList()
        fun set(value: String?, key: String, vararg others: String) {
            if (value == null) return
            val keys = listOf(key, *others)
            list.removeAll { c -> keys.any { it.equals(c.substringBefore('='), true) } }
            if (value.isNotEmpty()) list += "$key=$value"
        }
        set(edit.title, "TITLE")
        set(edit.artist, "ARTIST")
        set(edit.album, "ALBUM")
        set(edit.albumArtist, "ALBUMARTIST", "ALBUM ARTIST")
        set(edit.year, "DATE", "YEAR")
        set(edit.genre, "GENRE")
        set(edit.track, "TRACKNUMBER")
        set(edit.lyrics, "LYRICS", "UNSYNCEDLYRICS")

        val newCover = edit.picture != null || edit.removePicture
        if (newCover) set("", "METADATA_BLOCK_PICTURE", "COVERART", "COVERARTMIME")

        val comment = ByteArrayOutputStream()
        comment.write(le(vendor.size))
        comment.write(vendor)
        comment.write(le(list.size))
        list.forEach { val b = it.toByteArray(Charsets.UTF_8); comment.write(le(b.size)); comment.write(b) }

        val blocks = parsed.blocks.filter { it.type != 1 && it.type != 4 && !(newCover && it.type == 6) }.toMutableList()
        blocks.add(1, Block(4, comment.toByteArray()))
        edit.picture?.takeIf { !edit.removePicture }?.let {
            val mime = it.mime.toByteArray(LATIN)
            blocks += Block(6, bytes(be(3), be(mime.size), mime, be(0), ByteArray(16), be(it.data.size), it.data))
        }
        blocks += Block(1, ByteArray(4096))

        source.copy(0, parsed.start, out)
        out.put("fLaC".toByteArray(LATIN))
        blocks.forEachIndexed { i, block ->
            val n = block.data.size
            if (n > 0xFFFFFF) throw TagException("The cover is too large for FLAC")
            val type = block.type or if (i == blocks.lastIndex) 128 else 0
            out.put(byteArrayOf(type.toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte()))
            out.put(block.data)
        }
        source.copy(parsed.audio, source.size(), out)
    }
}

// ---------------------------------------------------------------- M4A / MP4

private object Mp4 {
    class Top(val type: String, val start: Long, val size: Long, val header: Int)

    /** a box either holds child boxes (after [data], then [tail]) or is a leaf with only [data] */
    class Box(val type: String, var data: ByteArray, val children: MutableList<Box>? = null, val tail: ByteArray = ByteArray(0)) {
        fun child(t: String) = children?.firstOrNull { it.type == t }
        fun bytes(): ByteArray {
            val inner = if (children == null) data else bytes(data, *children.map { it.bytes() }.toTypedArray(), tail)
            return bytes(be(inner.size + 8), type.toByteArray(LATIN), inner)
        }
    }

    private val containers = setOf("moov", "trak", "mdia", "minf", "stbl", "udta", "meta", "ilst")

    fun top(file: FileChannel): List<Top> {
        val out = mutableListOf<Top>()
        var at = 0L
        val end = file.size()
        while (at < end) {
            if (end - at < 8) throw TagException("Damaged M4A file")
            val head = file.bytes(at, 8)
            var size = head.int(0).toLong() and 0xFFFFFFFFL
            var header = 8
            if (size == 1L) {
                size = file.bytes(at + 8, 8).long(0)
                header = 16
            } else if (size == 0L) size = end - at
            if (size < header || size > end - at) throw TagException("The file is cut short or damaged")
            out += Top(String(head, 4, 4, LATIN), at, size, header)
            at += size
        }
        return out
    }

    private fun parse(type: String, payload: ByteArray, parent: String): Box {
        // children of ilst are kept whole; only containers on the way to the tags and offset tables are opened
        if (type !in containers || parent == "ilst") return Box(type, payload)
        var at = 0
        if (type == "meta" && !(payload.size >= 8 && String(payload, 4, 4, LATIN) == "hdlr")) at = 4
        if (at > payload.size) throw TagException("Damaged M4A file")
        val prefix = payload.copyOfRange(0, at)
        val children = mutableListOf<Box>()
        while (payload.size - at >= 8) {
            val size = payload.int(at)
            if (size < 8 || size > payload.size - at) throw TagException("Damaged or unusual M4A file, left untouched")
            val name = String(payload, at + 4, 4, LATIN)
            children += parse(name, payload.copyOfRange(at + 8, at + size), type)
            at += size
        }
        return Box(type, prefix, children, payload.copyOfRange(at, payload.size))
    }

    private fun moov(file: FileChannel, atoms: List<Top>): Pair<Top, Box> {
        val at = atoms.singleOrNull { it.type == "moov" } ?: throw TagException("Damaged M4A file")
        if (at.size > MAX_TAG) throw TagException("M4A header is too large")
        return at to parse("moov", file.bytes(at.start + at.header, (at.size - at.header).toInt()), "")
    }

    private fun ilst(moov: Box) = moov.children!!.filter { it.type == "udta" }.firstNotNullOfOrNull { it.child("meta")?.child("ilst") }

    private class Value(val kind: Int, val bytes: ByteArray)

    private fun value(item: Box?): Value? {
        val b = item?.data ?: return null
        if (b.size < 16 || String(b, 4, 4, LATIN) != "data") return null
        val size = b.int(0)
        if (size < 16 || size > b.size) return null
        return Value(b.int(8), b.copyOfRange(16, size))
    }

    fun read(file: FileChannel): Tags {
        val list = ilst(moov(file, top(file)).second)
        fun get(type: String) = value(list?.child(type))?.let { String(it.bytes, if (it.kind == 2) Charsets.UTF_16BE else Charsets.UTF_8) }.orEmpty()
        val number = value(list?.child("trkn"))?.bytes
        val track = if (number != null && number.size >= 6) {
            val n = (number.u(2) shl 8) or number.u(3)
            val total = (number.u(4) shl 8) or number.u(5)
            if (total > 0) "$n/$total" else if (n > 0) "$n" else ""
        } else ""
        val genre = get("\u00a9gen").ifEmpty {
            value(list?.child("gnre"))?.bytes?.takeIf { it.size >= 2 }?.let { genres.getOrNull(((it.u(0) shl 8) or it.u(1)) - 1) }.orEmpty()
        }
        val cover = value(list?.child("covr"))?.let { Picture(if (it.kind == 14) "image/png" else "image/jpeg", it.bytes) }
        return Tags(title = get("\u00a9nam"), artist = get("\u00a9ART"), album = get("\u00a9alb"), albumArtist = get("aART"),
            year = get("\u00a9day"), genre = genre, track = track, lyrics = get("\u00a9lyr"), picture = cover)
    }

    private fun numbers(text: String): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val parts = text.split('/').map { it.trim().toIntOrNull() }
        if (parts.size > 2 || parts.any { it == null || it !in 0..65535 }) throw TagException("Track number must look like 3 or 3/12")
        return parts[0]!! to (parts.getOrNull(1) ?: 0)
    }

    fun trackText(text: String) = numbers(text).let { (n, total) -> if (total > 0) "$n/$total" else if (n > 0) "$n" else "" }

    private fun item(type: String, kind: Int, value: ByteArray) =
        Box(type, bytes(be(value.size + 16), "data".toByteArray(LATIN), be(kind), be(0), value))

    private fun apply(list: MutableList<Box>, edit: TagEdit) {
        fun put(type: String, box: Box?) {
            val at = list.indexOfFirst { it.type == type }
            list.removeAll { it.type == type }
            if (box != null) list.add(if (at < 0) list.size else minOf(at, list.size), box)
        }
        fun text(type: String, value: String?) {
            if (value != null) put(type, if (value.isEmpty()) null else item(type, 1, value.toByteArray()))
        }
        text("\u00a9nam", edit.title)
        text("\u00a9ART", edit.artist)
        text("\u00a9alb", edit.album)
        text("aART", edit.albumArtist)
        text("\u00a9day", edit.year)
        if (edit.genre != null) put("gnre", null)
        text("\u00a9gen", edit.genre)
        text("\u00a9lyr", edit.lyrics)
        if (edit.track != null) {
            val (n, total) = numbers(edit.track)
            put("trkn", if (n == 0 && total == 0) null else
                item("trkn", 0, byteArrayOf(0, 0, (n ushr 8).toByte(), n.toByte(), (total ushr 8).toByte(), total.toByte(), 0, 0)))
        }
        if (edit.removePicture) put("covr", null)
        else edit.picture?.let { put("covr", item("covr", if (it.mime == "image/png") 14 else 13, it.data)) }
    }

    private fun tables(box: Box): List<Box> =
        if (box.type == "stco" || box.type == "co64") listOf(box) else box.children.orEmpty().flatMap { tables(it) }

    private fun offsets(table: Box): LongArray {
        val wide = table.type == "co64"
        val count = table.data.int(4)
        if (count < 0 || 8L + count.toLong() * (if (wide) 8 else 4) > table.data.size) throw TagException("Damaged M4A file")
        return LongArray(count) { if (wide) table.data.long(8 + it * 8) else table.data.int(8 + it * 4).toLong() and 0xFFFFFFFFL }
    }

    /** everything that sat after the old header has moved by [delta] bytes */
    private fun shift(moov: Box, from: Long, delta: Long) {
        tables(moov).forEach { table ->
            val data = table.data.copyOf()
            offsets(table).forEachIndexed { i, offset ->
                if (offset < from) return@forEachIndexed
                val moved = offset + delta
                if (table.type == "co64") {
                    be((moved ushr 32).toInt()).copyInto(data, 8 + i * 8)
                    be(moved.toInt()).copyInto(data, 12 + i * 8)
                } else {
                    if (moved > 0xFFFFFFFFL) throw TagException("The file is too large to edit")
                    be(moved.toInt()).copyInto(data, 8 + i * 4)
                }
            }
            table.data = data
        }
    }

    fun write(source: FileChannel, out: FileChannel, edit: TagEdit) {
        val atoms = top(source)
        if (atoms.any { it.type == "moof" }) throw TagException("Fragmented M4A files cannot be edited safely")
        val (place, moov) = moov(source, atoms)

        var udta = moov.children!!.firstOrNull { it.type == "udta" && it.child("meta") != null } ?: moov.child("udta")
        if (udta == null) udta = Box("udta", ByteArray(0), mutableListOf()).also { moov.children.add(it) }
        var meta = udta.child("meta")
        if (meta == null) {
            val handler = bytes(ByteArray(8), "mdirappl".toByteArray(LATIN), ByteArray(9))
            meta = Box("meta", ByteArray(4), mutableListOf(Box("hdlr", handler))).also { udta.children!!.add(it) }
        }
        val list = meta.child("ilst") ?: Box("ilst", ByteArray(0), mutableListOf()).also { meta.children!!.add(it) }
        apply(list.children!!, edit)

        shift(moov, place.start + place.size, moov.bytes().size - place.size)
        val header = moov.bytes()
        atoms.forEach { if (it === place) out.put(header) else source.copy(it.start, it.start + it.size, out) }
    }

    fun media(file: FileChannel): List<Pair<Long, Long>> =
        top(file).filter { it.type == "mdat" }.map { it.start + it.header to it.start + it.size }
            .ifEmpty { throw TagException("No audio found in the file") }

    /** every chunk the player looks up must still point at the same sound */
    fun checkOffsets(source: File, target: File) {
        FileInputStream(source).use { a ->
            FileInputStream(target).use { b ->
                val old = tables(moov(a.channel, top(a.channel)).second).flatMap { offsets(it).toList() }
                val new = tables(moov(b.channel, top(b.channel)).second).flatMap { offsets(it).toList() }
                if (old.size != new.size) throw TagException("Check failed: chunk table")
                old.indices.forEach { i ->
                    val n = minOf(16L, a.channel.size() - old[i]).toInt()
                    if (!a.channel.bytes(old[i], n).contentEquals(b.channel.bytes(new[i], n))) throw TagException("Check failed: chunk offsets")
                }
            }
        }
    }
}
