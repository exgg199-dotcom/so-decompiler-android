FROM --platform=linux/amd64 python:3.11-slim

LABEL org.opencontainers.image.source="https://github.com/exgg199-dotcom/so-decompiler-android"

ENV DEBIAN_FRONTEND=noninteractive \
    PYTHONUNBUFFERED=1 \
    PYTHONPATH=/app \
    PIP_NO_CACHE_DIR=1 \
    GHIDRA_VERSION=11.1.2 \
    GHIDRA_DATE=20240709 \
    GHIDRA_HOME=/opt/ghidra \
    JAVA_HOME=/opt/java/openjdk

ENV PATH="${JAVA_HOME}/bin:${GHIDRA_HOME}:${PATH}"

RUN apt-get update && apt-get install -y --no-install-recommends \
    ca-certificates \
    curl \
    unzip \
    git \
    build-essential \
    libffi-dev \
    libssl-dev \
    libstdc++6 \
    && rm -rf /var/lib/apt/lists/*

# Install Temurin JDK 21 (required by Ghidra 11.1+)
RUN mkdir -p /opt/java && \
    curl -fsSL "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse" \
    -o /tmp/jdk21.tar.gz && \
    tar -xzf /tmp/jdk21.tar.gz -C /opt && \
    mv /opt/jdk-21* "${JAVA_HOME}" && \
    rm -f /tmp/jdk21.tar.gz

# Install Ghidra headless
RUN curl -fsSL "https://github.com/NationalSecurityAgency/ghidra/releases/download/Ghidra_${GHIDRA_VERSION}_build/ghidra_${GHIDRA_VERSION}_PUBLIC_${GHIDRA_DATE}.zip" \
    -o /tmp/ghidra.zip && \
    unzip -q /tmp/ghidra.zip -d /opt && \
    mv "/opt/ghidra_${GHIDRA_VERSION}_PUBLIC" "${GHIDRA_HOME}" && \
    rm -f /tmp/ghidra.zip && \
    chmod +x "${GHIDRA_HOME}/support/analyzeHeadless"

WORKDIR /app

COPY requirements.txt .
RUN pip install --upgrade pip && \
    pip install -r requirements.txt && \
    pip install angr

COPY app ./app
COPY worker ./worker
COPY scripts ./scripts

RUN mkdir -p /data/jobs

EXPOSE 8000

CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8000"]
