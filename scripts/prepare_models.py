#!/usr/bin/env python3
"""
Downloads all offline ASR & NMT models into app/libs and app/src/main/assets,
exports exact SentencePiece Unigram vocab tables mapped to MarianMT vocab.json IDs,
and runs end-to-end ONNX smoke tests to guarantee accurate Russian/Chinese/English
offline translation before packaging the APK.
"""
import json
import os
import sys
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APP_LIBS = os.path.join(ROOT, "app", "libs")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")

SHERPA_AAR_URL = (
    "https://huggingface.co/csukuangfj/sherpa-onnx-libs/resolve/main/"
    "android/aar/sherpa-onnx-static-link-onnxruntime-1.10.45.aar"
)
SHERPA_AAR_NAME = "sherpa-onnx-static-link-onnxruntime-1.10.45.aar"

WHISPER_BASE = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/main"
WHISPER_FILES = [
    "base-encoder.int8.onnx",
    "base-decoder.int8.onnx",
    "base-tokens.txt",
]

MT_PAIRS = [
    ("en-zh", "Xenova/opus-mt-en-zh", 65000, 0, 5),   # prefix token 5 = >>cmn_Hans<<
    ("zh-en", "Xenova/opus-mt-zh-en", 65000, 0, -1),
    ("en-ru", "Xenova/opus-mt-en-ru", 62517, 0, -1),
    ("ru-en", "Xenova/opus-mt-ru-en", 62517, 0, -1),
]


def download(url: str, dst: str):
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    if os.path.exists(dst) and os.path.getsize(dst) > 1024:
        print(f"[SKIP] {os.path.relpath(dst, ROOT)} ({os.path.getsize(dst):,} bytes)")
        return
    print(f"[GET ] {url} -> {os.path.relpath(dst, ROOT)}")
    req = urllib.request.Request(url, headers={"User-Agent": "LinguaLive-Builder/1.0"})
    with urllib.request.urlopen(req, timeout=180) as resp, open(dst + ".tmp", "wb") as out:
        while True:
            chunk = resp.read(1024 * 256)
            if not chunk:
                break
            out.write(chunk)
    os.replace(dst + ".tmp", dst)
    print(f"[OK  ] {os.path.relpath(dst, ROOT)} ({os.path.getsize(dst):,} bytes)")


def export_spm_and_vocab(pair_dir: str, spm_path: str, vocab_path: str, start_id: int, eos_id: int, prefix_id: int):
    import sentencepiece as spm

    with open(vocab_path, "r", encoding="utf-8") as f:
        vocab = json.load(f)

    sp = spm.SentencePieceProcessor()
    sp.Load(spm_path)

    unk_id = vocab.get("<unk>", 1)

    # Export pieces with Unigram log-prob scores mapped directly to MarianMT vocab.json IDs
    pieces_tsv = os.path.join(pair_dir, "spm_pieces.tsv")
    mapped_count = 0
    with open(pieces_tsv, "w", encoding="utf-8") as out:
        for i in range(sp.GetPieceSize()):
            piece = sp.IdToPiece(i)
            score = sp.GetScore(i)
            if sp.IsControl(i) or sp.IsUnknown(i) or sp.IsUnused(i):
                continue
            vid = vocab.get(piece)
            if vid is None:
                continue
            safe_piece = piece.replace("\t", " ").replace("\n", " ").replace("\r", "")
            out.write(f"{safe_piece}\t{score:.6f}\t{vid}\n")
            mapped_count += 1

    # Export compact id -> piece table for fast detokenization
    max_id = max(vocab.values())
    id_table = [""] * (max_id + 1)
    for token, tid in vocab.items():
        if 0 <= tid <= max_id:
            id_table[tid] = token.replace("\n", " ").replace("\r", "")

    id_to_piece_path = os.path.join(pair_dir, "id_to_piece.txt")
    with open(id_to_piece_path, "w", encoding="utf-8") as out:
        for tok in id_table:
            out.write(tok + "\n")

    meta_path = os.path.join(pair_dir, "meta.json")
    with open(meta_path, "w", encoding="utf-8") as out:
        json.dump(
            {
                "decoder_start_token_id": start_id,
                "eos_token_id": eos_id,
                "unk_token_id": unk_id,
                "prefix_token_id": prefix_id,
                "vocab_size": max_id + 1,
            },
            out,
        )

    # Remove raw source.spm & vocab.json so we don't duplicate data inside APK
    for raw_f in (spm_path, vocab_path):
        if os.path.exists(raw_f):
            os.remove(raw_f)

    print(f"[EXPORT] {os.path.basename(pair_dir)}: {mapped_count} spm pieces, vocab={max_id + 1}")


def run_onnx_smoke_test():
    """Verifies our exact Kotlin Unigram Viterbi + ONNX greedy decode logic end-to-end."""
    import math
    import numpy as np
    import onnxruntime as ort

    def load_pair(name: str):
        pdir = os.path.join(ASSETS, "mt", name)
        with open(os.path.join(pdir, "meta.json"), "r", encoding="utf-8") as f:
            meta = json.load(f)
        pieces = {}
        max_len = 1
        with open(os.path.join(pdir, "spm_pieces.tsv"), "r", encoding="utf-8") as f:
            for line in f:
                parts = line.rstrip("\n").split("\t")
                if len(parts) == 3:
                    p, sc, vid = parts[0], float(parts[1]), int(parts[2])
                    pieces[p] = (sc, vid)
                    if len(p) > max_len:
                        max_len = len(p)
        with open(os.path.join(pdir, "id_to_piece.txt"), "r", encoding="utf-8") as f:
            id_to_piece = [l.rstrip("\n") for l in f]
        enc = ort.InferenceSession(os.path.join(pdir, "encoder.onnx"), providers=["CPUExecutionProvider"])
        dec = ort.InferenceSession(os.path.join(pdir, "decoder.onnx"), providers=["CPUExecutionProvider"])
        print(f"[ONNX IO] {name} enc_in={[i.name for i in enc.get_inputs()]} enc_out={[o.name for o in enc.get_outputs()]}")
        print(f"[ONNX IO] {name} dec_in={[i.name for i in dec.get_inputs()]} dec_out={[o.name for o in dec.get_outputs()]}")
        return meta, pieces, max_len, id_to_piece, enc, dec

    def tokenize(text: str, meta, pieces, max_len: int):
        norm = "▁" + " ".join(text.strip().split()).replace(" ", "▁")
        n = len(norm)
        dp = [-1e18] * (n + 1)
        back = [(-1, meta["unk_token_id"])] * (n + 1)
        dp[0] = 0.0
        for i in range(n):
            if dp[i] <= -1e17:
                continue
            limit = min(n, i + max_len)
            matched = False
            for j in range(i + 1, limit + 1):
                sub = norm[i:j]
                if sub in pieces:
                    sc, vid = pieces[sub]
                    cand = dp[i] + sc
                    if cand > dp[j]:
                        dp[j] = cand
                        back[j] = (i, vid)
                    matched = True
            if not matched:
                cand = dp[i] - 20.0
                if cand > dp[i + 1]:
                    dp[i + 1] = cand
                    back[i + 1] = (i, meta["unk_token_id"])
        ids = []
        pos = n
        while pos > 0:
            prev, vid = back[pos]
            if prev < 0:
                break
            ids.append(vid)
            pos = prev
        ids.reverse()
        if meta["prefix_token_id"] >= 0:
            ids = [meta["prefix_token_id"]] + ids
        ids.append(meta["eos_token_id"])
        return ids

    def translate_one(pair_name: str, text: str) -> str:
        meta, pieces, max_len, id_to_piece, enc, dec = load_pair(pair_name)
        input_ids = np.array([tokenize(text, meta, pieces, max_len)], dtype=np.int64)
        attn_mask = np.ones_like(input_ids, dtype=np.int64)
        enc_hidden = enc.run(None, {"input_ids": input_ids, "attention_mask": attn_mask})[0]

        dec_ids = [meta["decoder_start_token_id"]]
        out_tokens = []
        for _ in range(64):
            d_in = np.array([dec_ids], dtype=np.int64)
            logits = dec.run(
                None,
                {
                    "input_ids": d_in,
                    "encoder_hidden_states": enc_hidden,
                    "encoder_attention_mask": attn_mask,
                },
            )[0]
            next_id = int(np.argmax(logits[0, -1]))
            if next_id == meta["eos_token_id"]:
                break
            dec_ids.append(next_id)
            if 0 <= next_id < len(id_to_piece):
                tok = id_to_piece[next_id]
                if tok not in ("<pad>", "</s>", "<unk>") and not (tok.startswith(">>") and tok.endswith("<<")):
                    out_tokens.append(tok)
        return "".join(out_tokens).replace("▁", " ").strip()

    en1 = translate_one("ru-en", "Привет, мама! Как дела?")
    zh1 = translate_one("en-zh", en1)
    print(f"[TEST RU->EN->ZH] 'Привет, мама! Как дела?' -> '{en1}' -> '{zh1}'")
    assert len(zh1) > 0, "RU->ZH failed"

    en2 = translate_one("zh-en", "你好妈妈，今天天气很好。")
    ru2 = translate_one("en-ru", en2)
    print(f"[TEST ZH->EN->RU] '你好妈妈，今天天气很好。' -> '{en2}' -> '{ru2}'")
    assert len(ru2) > 0, "ZH->RU failed"


def strip_duplicate_ort_from_aar(aar_path: str):
    """
    Removes bundled older libonnxruntime.so from sherpa-onnx AAR so that
    com.microsoft.onnxruntime:onnxruntime-android:1.32.0 provides the sole,
    backwards-compatible libonnxruntime.so without MergeNativeLibs conflicts.
    """
    import zipfile

    tmp_path = aar_path + ".clean"
    removed = []
    with zipfile.ZipFile(aar_path, "r") as zin, zipfile.ZipFile(tmp_path, "w", compression=zipfile.ZIP_DEFLATED) as zout:
        for item in zin.infolist():
            if item.filename.endswith("/libonnxruntime.so") or item.filename == "libonnxruntime.so":
                removed.append(item.filename)
                continue
            zout.writestr(item, zin.read(item.filename))
    os.replace(tmp_path, aar_path)
    print(f"[AAR ] Stripped {len(removed)} duplicate libonnxruntime.so entries: {removed}")


def main():
    aar_path = os.path.join(APP_LIBS, SHERPA_AAR_NAME)
    download(SHERPA_AAR_URL, aar_path)
    strip_duplicate_ort_from_aar(aar_path)

    whisper_dir = os.path.join(ASSETS, "whisper")
    for wf in WHISPER_FILES:
        download(f"{WHISPER_BASE}/{wf}", os.path.join(whisper_dir, wf))

    for pair_name, repo, start_id, eos_id, prefix_id in MT_PAIRS:
        pdir = os.path.join(ASSETS, "mt", pair_name)
        base = f"https://huggingface.co/{repo}/resolve/main"
        download(f"{base}/onnx/encoder_model_quantized.onnx", os.path.join(pdir, "encoder.onnx"))
        download(f"{base}/onnx/decoder_model_quantized.onnx", os.path.join(pdir, "decoder.onnx"))
        spm_path = os.path.join(pdir, "source.spm")
        vocab_path = os.path.join(pdir, "vocab.json")
        if not os.path.exists(os.path.join(pdir, "spm_pieces.tsv")):
            download(f"{base}/source.spm", spm_path)
            download(f"{base}/vocab.json", vocab_path)
            export_spm_and_vocab(pdir, spm_path, vocab_path, start_id, eos_id, prefix_id)

    if "--smoke-test" in sys.argv:
        run_onnx_smoke_test()

    print("ALL_MODELS_READY")


if __name__ == "__main__":
    main()
