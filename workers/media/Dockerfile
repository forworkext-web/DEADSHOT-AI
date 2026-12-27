FROM python:3.12-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1 PIP_NO_CACHE_DIR=1
# The media worker is a self-hosted Linux service. Heavy render dependencies stay out of the Android APK.
RUN apt-get update && apt-get install -y --no-install-recommends \
    ffmpeg blender tesseract-ocr tesseract-ocr-eng tesseract-ocr-ben mediainfo openimageio-tools fonts-dejavu-core \
    git curl unzip xz-utils ca-certificates build-essential cmake pkg-config nasm \
    libopenblas-dev libsndfile1 autoconf automake libtool \
    xorg-dev libglu1-mesa-dev mesa-common-dev mesa-utils \
    libgl1 libxrender1 libxext6 libsm6 libice6 libfontconfig1 libfreetype6 \
    libx11-6 libxcb1 libxcb-shm0 libxcb-xfixes0 libxcb-icccm4 libxcb-image0 \
    libxcb-keysyms1 libxcb-render-util0 libxcb-xinerama0 libxcb-randr0 \
    libxcb-shape0 libxcb-sync1 libxcb-xkb1 libxcb-util1 libglib2.0-0 libnss3 \
    libasound2 libdbus-1-3 libxkbcommon0 libxkbcommon-x11-0 libopengl0 libegl1 libxrandr2 libgomp1 \
    libxfixes3 libxdamage1 libxcomposite1 libxcursor1 libxi6 \
 && rm -rf /var/lib/apt/lists/*
WORKDIR /opt/deadshot
COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

# Toucan is pinned to an immutable Apache-2.0 source revision. It supplies the
# full OTIO image graph: multi-track compositing, gaps, transitions, OpenFX
# effects, generators and transforms. No account or hosted service is required.
ARG TOUCAN_COMMIT=8cfbaf87417d3901b6c2aeb09bacac3112aafa09
RUN pip install --no-cache-dir cmake==3.31.6 \
 && git clone --filter=blob:none https://github.com/OpenTimelineIO/toucan.git /tmp/toucan \
 && git -C /tmp/toucan checkout --detach "${TOUCAN_COMMIT}" \
 && cmake -S /tmp/toucan/cmake/SuperBuild -B /tmp/toucan/sbuild-Release \
      -DCMAKE_INSTALL_PREFIX=/opt/toucan/install-Release \
      -DCMAKE_PREFIX_PATH=/opt/toucan/install-Release \
      -DCMAKE_BUILD_TYPE=Release -Dtoucan_FFmpeg_MINIMAL=ON \
 && cmake --build /tmp/toucan/sbuild-Release --parallel 2 --config Release \
 && cmake -S /tmp/toucan -B /tmp/toucan/build-Release \
      -DCMAKE_INSTALL_PREFIX=/opt/toucan/install-Release \
      -DCMAKE_PREFIX_PATH=/opt/toucan/install-Release \
      -DCMAKE_BUILD_TYPE=Release -Dtoucan_VIEW=OFF \
 && cmake --build /tmp/toucan/build-Release --parallel 2 --config Release \
 && cmake --build /tmp/toucan/build-Release --target install --config Release \
 && mkdir -p /usr/share/licenses/toucan \
 && cp /tmp/toucan/LICENSE /usr/share/licenses/toucan/LICENSE \
 && test -x /opt/toucan/install-Release/bin/toucan-render \
 && printf '#!/bin/sh\nexport LD_LIBRARY_PATH="/opt/toucan/install-Release/lib:/opt/toucan/install-Release/lib64:${LD_LIBRARY_PATH:-}"\nexec /opt/toucan/install-Release/bin/toucan-render "$@"\n' > /usr/local/bin/toucan-render \
 && chmod 0755 /usr/local/bin/toucan-render \
 && rm -rf /tmp/toucan

ARG WHISPER_CPP_REF=v1.7.3
RUN git clone --depth 1 --branch "${WHISPER_CPP_REF}" https://github.com/ggml-org/whisper.cpp.git /tmp/whisper.cpp \
 && cmake -S /tmp/whisper.cpp -B /tmp/whisper.cpp/build -DCMAKE_BUILD_TYPE=Release -DGGML_NATIVE=OFF -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=ON \
 && cmake --build /tmp/whisper.cpp/build --config Release --parallel 2 \
 && install -m 0755 /tmp/whisper.cpp/build/bin/main /usr/local/bin/whisper-cli \
 && rm -rf /tmp/whisper.cpp \
 && mkdir -p /models \
 && curl -fsSL "https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.bin" -o /models/ggml-tiny.bin \
 && echo "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21  /models/ggml-tiny.bin" | sha256sum -c - \
 && test "$(stat -c%s /models/ggml-tiny.bin)" -eq 77691713

ARG RNNOISE_REF=v0.1.1
RUN git clone --depth 1 --branch "${RNNOISE_REF}" https://github.com/xiph/rnnoise.git /tmp/rnnoise \
 && cd /tmp/rnnoise && ./autogen.sh && ./configure --prefix=/usr/local \
 && make -j2 && make install && ldconfig && rm -rf /tmp/rnnoise

ARG VMAF_VERSION=v3.2.1
RUN curl -fsSL "https://github.com/Netflix/vmaf/releases/download/${VMAF_VERSION}/vmaf-linux-x86_64-gcc.zip" -o /tmp/vmaf.zip \
 && echo "c0bb6d354f7009530fab5749e1309bd90f9c45a5a10e90250e6e558c48cfdd02  /tmp/vmaf.zip" | sha256sum -c - \
 && mkdir -p /opt/vmaf && unzip -q /tmp/vmaf.zip -d /opt/vmaf \
 && VMAF_BIN="$(find /opt/vmaf -type f -name vmaf -perm /111 -print -quit)" \
 && test -n "$VMAF_BIN" \
 && printf '#!/bin/sh\nexport LD_LIBRARY_PATH="%s/../lib:%s/../lib64:${LD_LIBRARY_PATH:-}"\nexec "%s" "$@"\n' "$(dirname "$VMAF_BIN")" "$(dirname "$VMAF_BIN")" "$VMAF_BIN" > /usr/local/bin/vmaf \
 && chmod 0755 /usr/local/bin/vmaf && rm -f /tmp/vmaf.zip

ARG NATRON_VERSION=v2.5.0
RUN curl -fL --retry 8 --retry-all-errors --retry-delay 5 --retry-max-time 300 "https://github.com/NatronGitHub/Natron/releases/download/${NATRON_VERSION}/Natron-2.5.0-Linux-x86_64-no-installer.tar.xz" -o /tmp/natron.tar.xz \
 && test "$(stat -c%s /tmp/natron.tar.xz)" -gt 100000000 \
 && mkdir -p /opt/natron && tar -xJf /tmp/natron.tar.xz -C /opt/natron \
 && NATRON_BIN="$(find /opt/natron -type f -name NatronRenderer -perm /111 -print -quit)" \
 && test -n "$NATRON_BIN" \
 && NATRON_HOME="$(dirname "$(dirname "$NATRON_BIN")")" \
 && printf '#!/bin/sh\nexport LD_LIBRARY_PATH="%s/lib:%s/lib64:${LD_LIBRARY_PATH:-}"\nexport NATRON_PLUGIN_PATH="%s/Plugins"\nexec "%s" "$@"\n' "$NATRON_HOME" "$NATRON_HOME" "$NATRON_HOME" "$NATRON_BIN" > /usr/local/bin/NatronRenderer \
 && chmod 0755 /usr/local/bin/NatronRenderer \
 && mkdir -p /opt/deadshot/natron-fixtures \
 && curl -fL --retry 8 --retry-all-errors --retry-delay 5 --retry-max-time 300 "https://raw.githubusercontent.com/NatronGitHub/Natron/c3a1f8f7fefdc6659b5921b19170d9d6106f8f53/Tests/data/OcioRoles-2.5.ntp" -o /opt/deadshot/natron-fixtures/OcioRoles-2.5.ntp \
 && curl -fL --retry 8 --retry-all-errors --retry-delay 5 --retry-max-time 300 "https://raw.githubusercontent.com/NatronGitHub/Natron/c3a1f8f7fefdc6659b5921b19170d9d6106f8f53/Tests/data/OcioRoles-2.5.pfm" -o /opt/deadshot/natron-fixtures/OcioRoles-2.5.pfm \
 && test "$(stat -c%s /opt/deadshot/natron-fixtures/OcioRoles-2.5.ntp)" -eq 45874 \
 && test "$(stat -c%s /opt/deadshot/natron-fixtures/OcioRoles-2.5.pfm)" -eq 3086 \
 && rm -f /tmp/natron.tar.xz

COPY app ./app
COPY tests ./tests
RUN useradd --create-home --uid 10001 deadshot && mkdir -p /work/jobs /models && chown -R deadshot:deadshot /work /opt/deadshot /models
USER deadshot
ENV HOME=/home/deadshot DEADSHOT_WORK_ROOT=/work/jobs
# Fail the image build if native OCR, image, speech, Blender or Natron operations are not functional.
RUN python tests/toolchain_ops_smoke.py
EXPOSE 8080
CMD ["uvicorn", "app.api:app", "--host", "0.0.0.0", "--port", "8080"]
