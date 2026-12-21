# Ask eval with the real models

`CanonicalRecallEvalTest` and the other JVM tests run Ask with stand-ins (a hash embedder and a stub answer model),
so they say nothing about how EmbeddingGemma 2 ranks memories or what Gemma answers. The Ask eval asks a fixed set of
questions on the phone, through the real models, and scores the result so a change can be measured before and after.

## Running it

Needs Kist Dev installed (`just deploy`) with EmbeddingGemma 2 and a Gemma model installed and selected in Local
Engine, and the phone on USB.

```bash
just eval before-nearby                  # whole set, ~5–10 min depending on the answer model
just eval quick place,ticket             # a subset: ids, categories or a language (nl, en)
just eval-compare eval-results/<a> eval-results/<b>
```

`just eval` keeps the screen on while plugged in, opens Kist Dev, starts the run, prints progress, and pulls the
report into `eval-results/<time>-<label>/` (`report.md`, `results.tsv`; the folder is git-ignored). A copy of the
report also lands in **Downloads/Kist eval** on the phone. Each report compares itself with the previous run on the
phone; `just eval-compare` compares any two runs.

Close other work in Kist Dev first: a running enrichment queue shares the models and slows the timings.

## What runs

1. The search model is warmed up (load time reported).
2. The eval vault ([`EvalVault`](../../core/engine/src/main/kotlin/io/github/tebben/kist/core/engine/eval/EvalVault.kt),
   50 memories) is written into its **own database, `kist_eval.db`**. Kist Dev's `kist.db` is never opened for
   writing. Memories are stored as enrichment would have stored them (OCR text, captions, receipt facts, event
   dates, tags), so the eval measures Ask and not OCR or captioning.
3. Real coordinates go through the normal place pipeline: two known places (Home in Den Haag, Office in Leiden)
   and town names from the bundled GeoNames index. That index names some spots differently from how people say
   them ("The Hague", "De Kieviet" for the Meijendel dunes, "Leidsebuurt-Noordoost" for the Museumplein, "Baixa" for central Lisbon); the place
   questions rely on that.
4. Every memory is embedded with the real search model (`updateSearchVectors`).
5. The selected Gemma is loaded (load time reported), then each question of
   [`AskEvalSet`](../../core/engine/src/main/kotlin/io/github/tebben/kist/core/engine/eval/AskEvalSet.kt) goes
   through the same `HybridRecallPipeline.ask` the Ask screen uses. Follow-ups ask their earlier questions first.

The eval asks every question as of **Friday 2026-12-18, 20:15**, whatever the phone's date, so "gisteren", "last
weekend" and "deze maand" mean the same thing on every run.

## The questions

73 questions, 40 Dutch and 33 English: receipts, exact spending sums, tickets, appointments, notes, photo captions,
relative dates, names (Marieke, Völker asked as "Volker", pastéis asked as "pasteis"), places (`in`, `bij`, `near`,
`in de buurt van`, a PDF about Den Haag without GPS, the "bij de Lidl" shop trap), three follow-ups, and three
questions the vault cannot answer, plus the passage, agenda and date questions added with PR 89. The
`ANSWER_STYLE` questions ask about notes that hold several moments (a day out, a weekend): the answer must name every
moment and place, keep before/after as written, and talk to the user ("jullie hebben", "you had") rather than as the
user ("we hebben", "we had"). The `LINKED` questions name one memory while the answer is in another that the user linked
to it (`EvalVault.links`, ADR 0028).

Each question names the memories that answer it and a few fact checks on the answer: a number, a name or a date in
any usual format (`13 februari`, `Feb 13th`, `2027-02-13`, `13-02`), compared without case or accents. Questions
without an answer must say so (`geen`, `not`, `couldn't` …). Checks are loose about wording on purpose; read the
answers in the report before trusting a single number.

## The report

| Metric | Meaning |
|---|---|
| **Passed** | Right memory in the prompt and every answer check passes. The headline number. |
| Answer correct | Answer checks pass, whatever was retrieved. |
| Right memory 1st / top 3 / in prompt | Rank of the first expected memory among the 5 that go to Gemma. |
| Mean reciprocal rank | Average of 1/rank (0 when missed). |
| All expected memories in prompt | For questions with several answers (two concerts, two photos). |
| Cited a right memory | The answer's `[MEM·…]` points at an expected memory. |
| Search / first answer text / full answer | Median and 90th percentile times per question. |

Then a before/after section (which questions now pass or fail, and rank moves), scores by category and language,
every failure with its answer and the memories Gemma saw, and a table of all answers.

The report ends with **Suggested links** (`EvalLinks`): how many of the pairs Kist would suggest belong together
(`EvalVault.related`, labelled by hand) at minimum scores from 0,40 to 0,90, every suggested pair with its reason and
score, and the pairs it missed. It sets `LinkSuggester.MIN_SCORE` (ADR 0028).

## Changing the set

- Add memories to `EvalVault` and questions to `AskEvalSet`; never reuse or rename a case id, since runs are
  compared by id. A run compared with an older set lists the new questions separately.
- Keep `EvalVault` dates on or before the eval day, and check new coordinates' town names (the test does).
- `AskEvalSetTest` checks ids, keys, place names and receipt totals, and runs the whole set with the JVM stand-ins
  (floor: half the questions retrieve the right memory). Its report is written to
  `core/engine/build/reports/ask-eval/`.
