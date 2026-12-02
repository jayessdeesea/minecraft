# record.sh's pure core: main's copy of a backlog item (the input file), the copy read (READ, or READ_ABSENT=1) and the
# named edits in; the new copy on stdout, or a refusal on stderr with nothing on stdout. Values come by ENVIRON, so a
# backslash in a path or a value is taken as written.
#   STATUS, STREAM          the front matter's `status:` / `stream:` line replaced whole (one already the value, CR
#                           aside, left as it is), or added before its closing ---; unguarded: set over whatever main
#                           holds, the last writer's
#   HISTORY <file>          entries (`- ` lines, two-space continuations) appended to `## History` - one main holds,
#                           whitespace collapsed and continuations joined, skipped, and one the file names twice
#                           appended once; no History, one added at the end
#   QSET=1, QUESTIONS <file> the body of `## Questions`; an empty file removes the section
#   NOTES_HEADING, NOTES    the `### <title>` subsection of `## Notes` and its body; an empty file removes it. No
#                           `## Notes`: one is made before `## Questions`, else before `## History`, else at the end
# Questions and the Notes subsection are written only while main's match the copy read - a copy someone else has
# changed since is never overwritten unseen - or already hold the file; else 8, with what changed. Lines compare with
# CR and trailing whitespace stripped, leading and trailing blank lines dropped. Every line not edited is written back
# byte for byte, a last line with no newline after it included.
# Sections: `## ` and `### ` headings outside fenced blocks (CommonMark: three or more backticks or tildes open, the
# same character at least as long closes); a section runs to the next heading of its level or higher.
# Exit 0 written; 2 a refusal of form (no front matter, a key or section twice, a history line of no form); 8 a guarded
# section changed on main since read; 6 a file not read.

function fail(code, msg) {
  printf "%s\n", msg > "/dev/stderr"
  failed = 1
  exit code
}

# a line as compared: CR and trailing whitespace gone
function clean(s) {
  sub(/[ \t\r]+$/, "", s)
  return s
}

function slurp(file, A,    n, line, r) {
  n = 0
  while ((r = (getline line < file)) > 0) A[++n] = line
  if (r < 0) fail(6, "record-edit: " file " not read")
  close(file)
  return n
}

# H[i]: the level of line i's heading, 0 for none or one in a fenced block; H["fm"]: the front matter's closing line, 0
# when there is none
function scan(A, n, H,    i, s, t, fc, flen, k, open) {
  H["fm"] = 0
  if (n > 0 && A[1] ~ /^---\r?$/) {
    for (i = 2; i <= n; i++) if (A[i] ~ /^---\r?$/) { H["fm"] = i; break }
  }
  open = 0
  for (i = 1; i <= n; i++) {
    H[i] = 0
    if (i <= H["fm"]) continue
    s = A[i]
    if (open) {
      t = s
      sub(/^ ? ? ?/, "", t)
      for (k = 0; substr(t, k + 1, 1) == fc; k++) ;
      if (k >= flen && substr(t, k + 1) ~ /^[ \t\r]*$/) open = 0
      continue
    }
    if (match(s, /^ ? ? ?(````*|~~~~*)/)) {
      t = substr(s, RSTART, RLENGTH)
      sub(/^ */, "", t)
      fc = substr(t, 1, 1)
      if (!(fc == "`" && index(substr(s, RSTART + RLENGTH), "`"))) {
        open = 1
        flen = length(t)
        continue
      }
    }
    if (match(s, /^#+([ \t\r]|$)/)) {
      t = s
      sub(/[^#].*$/, "", t)
      if (length(t) <= 6) H[i] = length(t)
    }
  }
}

# the lines from..to whose heading is `title` at `level`: their count, the first's span in S["s"]..S["e"]
function find(A, n, H, title, level, from, to, S,    i, j, c) {
  c = 0
  for (i = from; i <= to; i++) {
    if (H[i] != level || clean(A[i]) != title) continue
    if (++c > 1) continue
    S["s"] = i
    for (j = i + 1; j <= to && !(H[j] >= 1 && H[j] <= level); j++) ;
    S["e"] = j - 1
  }
  return c
}

# lines s..e as compared, one string
function body(A, s, e,    i, out, first, last) {
  first = 0
  for (i = s; i <= e; i++) if (clean(A[i]) != "") { if (!first) first = i; last = i }
  if (!first) return ""
  out = clean(A[first])
  for (i = first + 1; i <= last; i++) out = out "\n" clean(A[i])
  return out
}

# a file's lines as written back: CR and trailing whitespace gone, leading and trailing blank lines dropped, each ended
function text(file,    F, n, i, out, first, last) {
  n = slurp(file, F)
  first = 0
  for (i = 1; i <= n; i++) if (clean(F[i]) != "") { if (!first) first = i; last = i }
  out = ""
  if (first) for (i = first; i <= last; i++) out = out clean(F[i]) "\n"
  return out
}

function lastfull(s, e,    i) {
  for (i = e; i > s; i--) if (clean(L[i]) != "") return i
  return s
}

# a section or subsection s..e of main replaced by `t` (empty: removed), within its heading and its blank lines
function put(s, e, t,    i, f, l) {
  if (t == "") {
    for (i = s; i <= e; i++) SKIP[i] = 1
    for (i = s - 1; i > HL["fm"] && clean(L[i]) == ""; i--) SKIP[i] = 1
    if (e < n) BEFORE[e + 1] = "\n" BEFORE[e + 1]
    return
  }
  f = 0
  for (i = s + 1; i <= e; i++) if (clean(L[i]) != "") { if (!f) f = i; l = i }
  if (!f) { AFTER[s] = AFTER[s] t; return }
  for (i = f; i <= l; i++) SKIP[i] = 1
  REPL[f] = t
}

# the guard: 1 to write, 0 when main holds the file already; 8 when main's changed since read
function guard(what, pm, nm, pr, nr, nf,    D, k, i, msg) {
  if (pm == (nf != "") && (!pm || nm == nf)) return 0
  if (pm == pr && (!pm || nm == nr)) return 1
  msg = what " changed on main since the copy read (--read): nothing written - show the item again and write against main's\n"
  msg = msg "--- " what " as read" (pr ? "" : " (none)") "\n+++ " what " on main" (pm ? "" : " (none)")
  if (pr && nr != "") { k = split(nr, D, "\n"); for (i = 1; i <= k; i++) msg = msg "\n-" D[i] }
  if (pm && nm != "") { k = split(nm, D, "\n"); for (i = 1; i <= k; i++) msg = msg "\n+" D[i] }
  fail(8, msg)
}

# an entry as compared: whitespace collapsed, continuation lines joined
function key(e) {
  gsub(/[ \t\r\n]+/, " ", e)
  sub(/^ /, "", e)
  sub(/ $/, "", e)
  return e
}

function setkey(k, v,    i, c, at) {
  if (v == "") return
  c = 0
  for (i = 2; i < HL["fm"]; i++) if (L[i] ~ ("^" k ":")) { c++; at = i }
  if (c > 1) fail(2, k ": " c " times in the front matter: refused")
  if (c == 1) {
    line = L[at]
    sub(/\r$/, "", line)
    if (line != k ": " v) { SKIP[at] = 1; REPL[at] = k ": " v "\n" }
  } else {
    BEFORE[HL["fm"]] = BEFORE[HL["fm"]] k ": " v "\n"
  }
}

# bytes as they are: a Windows gawk otherwise drops each CR it reads and writes each LF as CRLF
BEGIN { BINMODE = 3 }

# a last line with no newline after it is written back with none
{ L[++n] = $0; eol = RT }

END {
  if (failed) exit
  STATUS = ENVIRON["STATUS"]; STREAM = ENVIRON["STREAM"]; HISTORY = ENVIRON["HISTORY"]; QSET = ENVIRON["QSET"]
  QUESTIONS = ENVIRON["QUESTIONS"]; NH = clean(ENVIRON["NOTES_HEADING"]); NOTES = ENVIRON["NOTES"]
  scan(L, n, HL)
  if (ENVIRON["READ_ABSENT"] == "" && ENVIRON["READ"] != "") {
    rn = slurp(ENVIRON["READ"], R)
    scan(R, rn, HR)
    read = 1
  }
  TAIL = ""

  if (STATUS != "" || STREAM != "") {
    if (!HL["fm"]) fail(2, "no front matter: a first line --- and a closing ---")
    setkey("status", STATUS)
    setkey("stream", STREAM)
  }

  hc = find(L, n, HL, "## History", 2, 1, n, HS)
  if (hc > 1 && (HISTORY != "" || QSET != "")) fail(2, "two ## History sections outside fenced blocks: refused")

  qc = find(L, n, HL, "## Questions", 2, 1, n, QS)
  if (qc > 1 && (QSET != "" || NH != "")) fail(2, "two ## Questions sections outside fenced blocks: refused")
  if (QSET != "") {
    pm = ("s" in QS)
    nm = pm ? body(L, QS["s"] + 1, QS["e"]) : ""
    pr = 0
    nr = ""
    if (read) {
      if (find(R, rn, HR, "## Questions", 2, 1, rn, RQ) > 1) fail(2, "two ## Questions in the copy read: refused")
      pr = ("s" in RQ)
      nr = pr ? body(R, RQ["s"] + 1, RQ["e"]) : ""
    }
    qt = text(QUESTIONS)
    if (guard("## Questions", pm, nm, pr, nr, substr(qt, 1, length(qt) - 1))) {
      qgone = pm && qt == ""
      if (pm) put(QS["s"], QS["e"], qt)
      else if (hc) BEFORE[HS["s"]] = BEFORE[HS["s"]] "## Questions\n" qt "\n"
      else TAILQ = "## Questions\n" qt
    }
  }

  if (NH != "") {
    if (NH !~ /^### ./) fail(2, NH ": not a subsection heading (### <title>)")
    nc = find(L, n, HL, "## Notes", 2, 1, n, NS)
    if (nc > 1) fail(2, "two ## Notes sections outside fenced blocks: refused")
    if (nc && find(L, n, HL, NH, 3, NS["s"] + 1, NS["e"], DS) > 1) fail(2, "two " NH " in ## Notes: refused")
    pm = ("s" in DS)
    nm = pm ? body(L, DS["s"] + 1, DS["e"]) : ""
    pr = 0
    nr = ""
    if (read && find(R, rn, HR, "## Notes", 2, 1, rn, RN) == 1) {
      if (find(R, rn, HR, NH, 3, RN["s"] + 1, RN["e"], RD) > 1) fail(2, "two " NH " in the copy read: refused")
      pr = ("s" in RD)
      nr = pr ? body(R, RD["s"] + 1, RD["e"]) : ""
    }
    nt = text(NOTES)
    if (guard(NH, pm, nm, pr, nr, substr(nt, 1, length(nt) - 1))) {
      if (pm) put(DS["s"], DS["e"], nt)
      else if (nt != "" && nc) { at = lastfull(NS["s"], NS["e"]); AFTER[at] = AFTER[at] "\n" NH "\n" nt }
      else if (nt != "") {
        # no Notes: made before Questions, else before History - after the blank line a removed Questions leaves
        # there, before Questions made there - else at the end
        made = "## Notes\n\n" NH "\n" nt
        if (("s" in QS) && !qgone) BEFORE[QS["s"]] = made "\n" BEFORE[QS["s"]]
        else if (hc && qgone) BEFORE[HS["s"]] = BEFORE[HS["s"]] made "\n"
        else if (hc) BEFORE[HS["s"]] = made "\n" BEFORE[HS["s"]]
        else TAILN = made
      }
    }
  }

  if (HISTORY != "") {
    if (hc) {
      e = ""
      for (i = HS["s"] + 1; i <= HS["e"]; i++) {
        if (L[i] ~ /^- /) { if (e != "") HAVE[key(e)] = 1; e = L[i] }
        else if (L[i] ~ /^  / && e != "") e = e "\n" L[i]
      }
      if (e != "") HAVE[key(e)] = 1
    }
    k = slurp(HISTORY, F)
    ne = 0
    for (i = 1; i <= k; i++) {
      s = clean(F[i])
      if (s == "") continue
      if (s ~ /^- /) E[++ne] = s "\n"
      else if (s ~ /^  / && ne) E[ne] = E[ne] s "\n"
      else fail(2, HISTORY ": line " i " is neither an entry (`- `) nor its continuation (two spaces): " s)
    }
    added = ""
    for (i = 1; i <= ne; i++) if (!(key(E[i]) in HAVE)) { added = added E[i]; HAVE[key(E[i])] = 1 }
    if (added != "") {
      if (hc) { at = lastfull(HS["s"], HS["e"]); AFTER[at] = AFTER[at] added }
      else TAILH = "## History\n" added
    }
  }

  out = ""
  for (i = 1; i <= n; i++) {
    out = out BEFORE[i]
    if (!SKIP[i]) out = out L[i] "\n"
    else if (REPL[i] != "") out = out REPL[i]
    out = out AFTER[i]
  }
  if (eol == "" && n && !SKIP[n] && AFTER[n] TAILN TAILQ TAILH == "") out = substr(out, 1, length(out) - 1)
  if (TAILN != "") out = out (out == "" || out ~ /\n\n$/ ? "" : "\n") TAILN
  if (TAILQ != "") out = out (out == "" || out ~ /\n\n$/ ? "" : "\n") TAILQ
  if (TAILH != "") out = out (out == "" || out ~ /\n\n$/ ? "" : "\n") TAILH
  printf "%s", out
}
