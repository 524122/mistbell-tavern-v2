# 新仓库从零开始：目前不需要额外 keep 规则。
# Room / Compose / OkHttp 的反射点由各自 artifact 的 consumer 规则覆盖。
# 引入 native 库（onnxruntime 等）时，按实测证据逐条补 keep，不要整包 keep。
