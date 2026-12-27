FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg blender tesseract-ocr tesseract-ocr-eng tesseract-ocr-ben mediainfo git ca-certificates build-essential cmake pkg-config libopenblas-dev libsndfile1 autoconf automake libtool && for pkg in natron openimageio-tools libvmaf-dev; do if apt-cache show "$pkg" >/dev/null 2>&1; then apt-get install -y --no-install-recommends "$pkg" || true; fi; done && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/deadshot
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
ARG WHISPER_CPP_REF=v1.7.3
RUN git clone --depth 1 --branch "${WHISPER_CPP_REF}" https://github.com/ggml-org/whisper.cpp.git /tmp/whisper.cpp && cmake -S /tmp/whisper.cpp -B /tmp/whisper.cpp/build -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=ON && cmake --build /tmp/whisper.cpp/build --config Release -j2 && install -m 0755 /tmp/whisper.cpp/build/bin/whisper-cli /usr/local/bin/whisper-cli && rm -rf /tmp/whisper.cpp
ARG RNNOISE_REF=0.1.1
RUN git clone --depth 1 --branch "${RNNOISE_REF}" https://github.com/xiph/rnnoise.git /tmp/rnnoise && cd /tmp/rnnoise && ./autogen.sh && ./configure --prefix=/usr/local && make -j2 && make install && ldconfig && rm -rf /tmp/rnnoise
COPY app ./app
RUN useradd --create-home --uid 10001 deadshot && mkdir -p /work/jobs /models && chown -R deadshot:deadshot /work /opt/deadshot
USER deadshot
ENV DEADSHOT_WORK_ROOT=/work/jobs
EXPOSE 8080
CMD ["uvicorn", "app.api:app", "--host", "0.0.0.0", "--port", "8080"]
