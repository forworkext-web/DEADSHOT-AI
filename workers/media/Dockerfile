FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg blender tesseract-ocr tesseract-ocr-eng tesseract-ocr-ben mediainfo git curl unzip xz-utils ca-certificates build-essential cmake pkg-config libopenblas-dev libsndfile1 autoconf automake libtool libgl1 libxrender1 libxext6 libsm6 libice6 libfontconfig1 libfreetype6 libx11-6 libxcb1 libxcb-shm0 libxcb-xfixes0 libglib2.0-0 libnss3 libasound2 libdbus-1-3 libxkbcommon0 libopengl0 libegl1 libxrandr2 libxfixes3 libxdamage1 libxcomposite1 libxcursor1 libxi6 && for pkg in natron openimageio-tools libvmaf-dev; do if apt-cache show "$pkg" >/dev/null 2>&1; then apt-get install -y --no-install-recommends "$pkg" || true; fi; done && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/deadshot
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt
ARG WHISPER_CPP_REF=v1.7.3
RUN git clone --depth 1 --branch "${WHISPER_CPP_REF}" https://github.com/ggml-org/whisper.cpp.git /tmp/whisper.cpp && cmake -S /tmp/whisper.cpp -B /tmp/whisper.cpp/build -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=ON && cmake --build /tmp/whisper.cpp/build --config Release -j2 && install -m 0755 /tmp/whisper.cpp/build/bin/main /usr/local/bin/whisper-cli && rm -rf /tmp/whisper.cpp
ARG RNNOISE_REF=v0.1.1
RUN git clone --depth 1 --branch "${RNNOISE_REF}" https://github.com/xiph/rnnoise.git /tmp/rnnoise && cd /tmp/rnnoise && ./autogen.sh && ./configure --prefix=/usr/local && make -j2 && make install && ldconfig && rm -rf /tmp/rnnoise
# Pin the VMAF CLI release and verify its published SHA-256 before installation.
ARG VMAF_VERSION=v3.2.1
RUN curl -fsSL "https://github.com/Netflix/vmaf/releases/download/${VMAF_VERSION}/vmaf-linux-x86_64-gcc.zip" -o /tmp/vmaf.zip \
 && echo "c0bb6d354f7009530fab5749e1309bd90f9c45a5a10e90250e6e558c48cfdd02  /tmp/vmaf.zip" | sha256sum -c - \
 && mkdir -p /opt/vmaf && unzip -q /tmp/vmaf.zip -d /opt/vmaf \
 && VMAF_BIN="$(find /opt/vmaf -type f -name vmaf -perm /111 -print -quit)" \
 && test -n "$VMAF_BIN" \
 && printf '#!/bin/sh\nexport LD_LIBRARY_PATH="%s/../lib:%s/../lib64:${LD_LIBRARY_PATH:-}"\nexec "%s" "$@"\n' "$(dirname "$VMAF_BIN")" "$(dirname "$VMAF_BIN")" "$VMAF_BIN" > /usr/local/bin/vmaf \
 && chmod 0755 /usr/local/bin/vmaf \
 && rm -f /tmp/vmaf.zip
# Natron is a separate headless compositing binary; keep it out of the Android APK.
ARG NATRON_VERSION=v2.5.0
RUN curl -fsSL "https://github.com/NatronGitHub/Natron/releases/download/${NATRON_VERSION}/Natron-2.5.0-Linux-x86_64-no-installer.tar.xz" -o /tmp/natron.tar.xz \
 && test "$(stat -c%s /tmp/natron.tar.xz)" -gt 100000000 \
 && mkdir -p /opt/natron && tar -xJf /tmp/natron.tar.xz -C /opt/natron \
 && NATRON_BIN="$(find /opt/natron -type f -name NatronRenderer -perm /111 -print -quit)" \
 && test -n "$NATRON_BIN" \
 && NATRON_HOME="$(dirname "$(dirname "$NATRON_BIN")")" \
 && printf '#!/bin/sh\nexport LD_LIBRARY_PATH="%s/lib:%s/lib64:${LD_LIBRARY_PATH:-}"\nexport NATRON_PLUGIN_PATH="%s/Plugins"\nexec "%s" "$@"\n' "$NATRON_HOME" "$NATRON_HOME" "$NATRON_HOME" "$NATRON_BIN" > /usr/local/bin/NatronRenderer \
 && chmod 0755 /usr/local/bin/NatronRenderer \
 && rm -f /tmp/natron.tar.xz
COPY app ./app
RUN useradd --create-home --uid 10001 deadshot && mkdir -p /work/jobs /models && chown -R deadshot:deadshot /work /opt/deadshot
USER deadshot
ENV DEADSHOT_WORK_ROOT=/work/jobs
EXPOSE 8080
CMD ["uvicorn", "app.api:app", "--host", "0.0.0.0", "--port", "8080"]
