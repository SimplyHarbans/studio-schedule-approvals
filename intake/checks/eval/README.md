# Which room requests should reach a coordinator?

The studio receives English and Norwegian requests. A useful draft must extract the right group size, access need and start time. A cancellation, policy question, incomplete note or conflicting count needs clarification. Staff must still review every draft.

| Local Qwen 2.5 model | Correct drafts and exports on six clear notes | Clear notes sent back for review | Unsuitable notes withheld |
| --- | ---: | ---: | ---: |
| 0.5B | 2/6 | 4/6 | 5/5 |
| 1.5B | 5/6 | 1/6 | 5/5 |

The larger model handled both languages. Both models withheld “Ønsker rom for 5 gjester kl. 13:00 med trinnfri adkomst.” Staff can fill those fields manually. Of the three additional probes at the end, both models accepted the English request, missed this Norwegian request and withheld the conflicting count.

**Decision.** Prefer 1.5B for a supervised trial on these examples. Eleven authored cases cannot establish production accuracy or time saved. Compare against manual entry and rules alone on a broader sample before rollout. These results describe the whole system, including deterministic checks on terms, intent and source quotations. The review step here is scripted. No booking or payment occurs.

## Inspect or reproduce

From the intake module, score the two saved runs without a model or network connection.

```sh
python3 -B checks/eval/evaluate.py
```

For a fresh run, use Linux or macOS, Python 3.11+, JDK 21 and Maven. Start Ollama on 127.0.0.1:11434. Keep its API on loopback. In another terminal run the following commands.

```sh
ollama pull qwen2.5:0.5b
ollama pull qwen2.5:1.5b
mvn package
python3 -B checks/eval/evaluate.py --jar target/intake-1.0.0.jar --out target/new-evaluation
```

Choose an unused output directory each time. The runner starts the local Spring app with a temporary coordinator account, signs in, warms the model, submits the same ordered inputs, checks reviewed exports and signs out. It records only synthetic notes, decisions, draft fields, reviewed exports and elapsed seconds. A nonzero result flags a failed check or an unavailable model. Review the coverage counts separately. A model can withhold every draft without producing a wrong suggestion.

The recorded pair used Spring Boot 4.2.0 and Spring AI 2.1.0 with Ollama 0.9.6 on CPU, temperature zero and Q4_K_M quantization. The recorded 0.5B digest starts with `a8b0c5157701` and the 1.5B digest with `65ec06548149`. Tags can change. Compare the full digests the runner prints when repeating. Timing includes the authenticated draft endpoint after one short warm-up chat. Treat it as a single observation on this hardware.
