# Runs on the rented GPU (vllm/vllm-openai image) from /workspace: teacher text, then both trainings. Logs in /tmp.
set -e
cd /workspace
python3 -c "from huggingface_hub import snapshot_download as s; s('Qwen/Qwen3-14B', ignore_patterns=['*.pth'])"
echo "== teacher"; python3 PortableHomer/train/teacher.py
echo "== merge"; python3 PortableHomer/train/merge.py
echo "== homer"; python3 PortableHomer/train/train.py v1 --hours 0.33 > /tmp/homer.out 2>&1
echo "== poet"; python3 TinyPoet/train/train.py v11 --hours 0.33 > /tmp/poet.out 2>&1
echo ALL-DONE
