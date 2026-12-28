# Runs on the rented GPU (vllm/vllm-openai image) from /workspace: teacher ballads, then training from Tiny Poet's weights.
set -e
cd /workspace
python3 -c "from huggingface_hub import snapshot_download as s; s('Qwen/Qwen3-14B', ignore_patterns=['*.pth'])"
echo "== teacher"; python3 Ballads/train/teacher.py
echo "== train"; python3 TinyPoet/train/train.py v1 --root Ballads/train --init TinyPoet/train/runs/v11/best.pt --lr 3e-4 --hours 0.12 > /tmp/train.out 2>&1
echo ALL-DONE
