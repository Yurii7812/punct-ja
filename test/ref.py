import sys, numpy as np, onnxruntime as ort
from tokenizers import Tokenizer
sys.path.insert(0,'ref'); from punct_ja import decode_punct4_labels, reconstruct_punct4_text
tk=Tokenizer.from_file('dl/tokenizer.json'); s=ort.InferenceSession('assets/model.onnx')
for t in sys.stdin.read().splitlines():
    e=tk.encode(t); x=np.array([e.ids]); l=s.run(['logits'],{'input_ids':x,'attention_mask':np.ones_like(x)})[0][0]
    print(reconstruct_punct4_text(t,e.offsets,decode_punct4_labels(l)))
