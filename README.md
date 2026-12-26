# Digital Signal Processing — PhD Coursework

## Overview

This repository presents coursework in **Digital Signal Processing** (*Processamento Digital de Sinais — PDS*), completed during my PhD in Informatics at the University of Brasília (UnB), Brazil.

The final project implements a five-band finite impulse response (FIR) audio equalizer in Java, with an interactive graphical interface, real-time adjustment of band gains, and spectral analysis of the processed output.

## Course archive | Acervo da disciplina

- [Plano de ensino original](course/plano-de-ensino.pdf) e [roteiro de estudos](course/roteiro-de-estudos.md)
- [Listas de exercícios — tópicos para revisão](exercises/README.md)
- [Bibliografia e materiais de apoio](references/README.md)

## Final project — Five-band FIR equalizer

| Band center | Nominal passband |
| --- | --- |
| 100 Hz | 0–215 Hz |
| 330 Hz | 215–665 Hz |
| 1 kHz | 665–2,150 Hz |
| 3.3 kHz | 2,150–6,650 Hz |
| 10 kHz | 6,650–22,050 Hz |

### Technical approach

- Sampling frequency: 44.1 kHz; mono or stereo input WAV, processed in stereo.
- 1,025 FIR coefficients per band, based on windowed-sinc low-pass prototypes and a Hamming window.
- Five filter bands combined using the linear amplitude equivalents of the selected dB gains.
- A 4,096-sample radix-2 FFT with a Hann window for the ten-band output spectrum.
- Flat response in the all-zero-dB preset, with a 512-sample group delay (approximately 11.61 ms).
- Java Swing for the graphical interface and Java Sound for audio playback.

## Repository structure

| File | Purpose |
| --- | --- |
| [src/Equalizador.java](src/Equalizador.java) | Original self-contained Java implementation. |
| [notebooks/Graficos_Equalizador_FIR.ipynb](notebooks/Graficos_Equalizador_FIR.ipynb) | Python analysis of frequency responses, filter length and gain presets. [Open in Colab](https://colab.research.google.com/github/candido-diogo/phd-digital-signal-processing/blob/main/notebooks/Graficos_Equalizador_FIR.ipynb). |
| [docs/relatorio-equalizador-fir.pdf](docs/relatorio-equalizador-fir.pdf) | Original technical report (public copy, registration number removed). |
| [results/testes.txt](results/testes.txt) | Numerical verification output. |
| [requirements.txt](requirements.txt) | Python library versions used during verification. |

## Run the equalizer

Install JDK 21. No external Java libraries or build tools are required.

```bash
cd src
java Equalizador.java
```

A graphical desktop and an audio output device are needed. Select **Abrir WAV** and choose your own authorized 44.1 kHz PCM WAV (16-bit mono or stereo). Use the sliders or presets to adjust the bands. The repository does not include any audio recording or demonstration video.

Run the numerical checks without opening the interface:

```bash
cd src
java Equalizador.java --teste
```

The original demo mode requires a local WAV named `eletronica.wav`; its generated audio and video are intentionally excluded from version control. Use only an audio file you are authorized to process.

## Reproduce the analytical plots

```bash
python -m pip install -r requirements.txt
```

Open the notebook in Jupyter or Colab and run its cells. It computes the filter responses from the coefficients; it does not require source audio. The plots already saved in the notebook are analytical graphics from the original coursework.

## Numerical verification

The Java checks were rerun under OpenJDK 21. The flat kernel maximum error was 2.776e-17, the PCM output matched the input after the 512-sample delay, and the spectral level of the verification tone was −9.031 dBFS RMS. The Python plotting code was also executed in a headless plotting environment with NumPy, SciPy and Matplotlib already installed. The interactive audio playback and demo-video modes were not rerun during this repository curation.

## Academic context

- **Institution:** University of Brasília (UnB), Brazil
- **Program:** Graduate Program in Informatics (PPGI)
- **Course:** Processamento Digital de Sinais (PDS)
- **Course code:** PPGI0199
- **Semester:** 2026.2
- **Author:** [Diogo de Santana Candido](https://github.com/candido-diogo)

## Project status

Completed doctoral coursework, maintained for educational and historical purposes. The public report and notebook omit the student registration number. The source code is unchanged.
