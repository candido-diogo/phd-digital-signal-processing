import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import javax.swing.*;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

public class Equalizador {
    static final int FS = 44100, M = 1025, K = M / 2, N = 4096, BLOCK = 256;
    static final double[] CUT = {215, 665, 2150, 6650};
    static final double[] EDGES = {0, 45, 90, 180, 355, 710, 1400, 2800, 5600, 11200, 22050};
    static final String[] BANDS = {"31", "63", "125", "250", "500", "1k", "2k", "4k", "8k", "16k"};
    static final String[] CENTERS = {"100 Hz", "330 Hz", "1 kHz", "3,3 kHz", "10 kHz"};
    static final AudioFormat FORMAT = new AudioFormat(FS, 16, 2, true, false);
    static final double[][] BANK = bank();
    static final int[][] PRESETS = {{0,0,0,0,0}, {9,5,0,-3,-4}, {-12,-8,0,0,0}, {-3,-2,0,6,9}};
    static final String[] MODES = {"Plano", "Graves +", "Graves −", "Agudos +"};

    static double[][] bank() {
        double[][] h = new double[5][M];
        for (int n = 0; n < M; n++) {
            int m = n - K;
            double window = .54 - .46 * Math.cos(2 * Math.PI * n / (M - 1));
            double previous = 0;
            for (int i = 0; i < 4; i++) {
                double fc = CUT[i];
                double low = m == 0 ? 2 * fc / FS : Math.sin(2 * Math.PI * fc * m / FS) / (Math.PI * m);
                h[i][n] = window * (low - previous);
                previous = low;
            }
            h[4][n] = window * ((m == 0 ? 1 : 0) - previous);
        }
        return h;
    }

    static double[] kernel(int[] gain) {
        double[] h = new double[M];
        for (int i = 0; i < 5; i++) {
            double a = Math.pow(10, gain[i] / 20.0);
            for (int n = 0; n < M; n++) h[n] += a * BANK[i][n];
        }
        return h;
    }

    static double db(double a) { return 20 * Math.log10(Math.max(1e-12, Math.abs(a))); }

    static double response(double[] h, double f) {
        double result = h[K];
        for (int m = 1; m <= K; m++) result += 2 * h[K + m] * Math.cos(2 * Math.PI * f * m / FS);
        return db(result);
    }

    static void fft(double[] re, double[] im) {
        for (int i = 1, j = 0; i < N; i++) {
            int b = N >> 1;
            while ((j & b) != 0) { j ^= b; b >>= 1; }
            j ^= b;
            if (i < j) { double a = re[i]; re[i] = re[j]; re[j] = a; }
        }
        for (int len = 2; len <= N; len *= 2) {
            for (int j = 0; j < len / 2; j++) {
                double angle = -2 * Math.PI * j / len;
                double c = Math.cos(angle), s = Math.sin(angle);
                for (int i = j; i < N; i += len) {
                    int k = i + len / 2;
                    double r = re[k] * c - im[k] * s, q = re[k] * s + im[k] * c;
                    re[k] = re[i] - r; im[k] = im[i] - q;
                    re[i] += r; im[i] += q;
                }
            }
        }
    }

    static final class Engine {
        final double[][] history = new double[2][M * 2];
        final double[][] recent = new double[2][N];
        int pos, samples;
        long clips;
        double[] target, current;
        int[] gains;

        void process(byte[] input, byte[] output, int frames, int[] next) {
            if (!Arrays.equals(gains, next)) { target = kernel(next); gains = next.clone(); }
            if (current == null) current = target;
            boolean changed = current != target;
            for (int i = 0; i < frames; i++) {
                double fade = (i + 1.0) / frames;
                int sampleIndex = samples & (N - 1);
                for (int ch = 0; ch < 2; ch++) {
                    int offset = 4 * i + 2 * ch;
                    short pcm = (short)((input[offset] & 255) | input[offset + 1] << 8);
                    double[] ring = history[ch];
                    ring[pos] = ring[pos + M] = pcm / 32768.0;
                    double y = 0;
                    int base = pos + M;
                    for (int n = 0; n < M; n++) {
                        double h = current[n];
                        if (changed) h += fade * (target[n] - h);
                        y += h * ring[base - n];
                    }
                    int value = (int)Math.round(y * 32768);
                    if (value < -32768 || value > 32767) clips++;
                    value = Math.max(-32768, Math.min(32767, value));
                    recent[ch][sampleIndex] = value / 32768.0;
                    output[offset] = (byte)value;
                    output[offset + 1] = (byte)(value >> 8);
                }
                if (++pos == M) pos = 0;
                samples++;
            }
            current = target;
        }

        double[] spectrum() {
            double[] powers = new double[10];
            double windowEnergy = 0;
            for (int ch = 0; ch < 2; ch++) {
                double[] r = new double[N], im = new double[N];
                for (int i = 0; i < N; i++) {
                    double w = .5 - .5 * Math.cos(2 * Math.PI * i / N);
                    r[i] = recent[ch][(samples + i) & (N - 1)] * w;
                    if (ch == 0) windowEnergy += w * w;
                }
                fft(r, im);
                for (int k = 0, b = 0; k <= N/2; k++) {
                    double f = k * (double)FS / N;
                    while (b < 9 && f >= EDGES[b + 1]) b++;
                    double factor = (k == 0 || k == N/2) ? 1 : 2;
                    powers[b] += factor * (r[k]*r[k] + im[k]*im[k]) / (2 * N * windowEnergy);
                }
            }
            for (int b = 0; b < 10; b++) powers[b] = 10 * Math.log10(Math.max(1e-12, powers[b]));
            return powers;
        }
    }

    static byte[] load(File file) throws Exception {
        try (AudioInputStream source = AudioSystem.getAudioInputStream(file)) {
            AudioFormat f = source.getFormat();
            if (f.getSampleRate() != FS || f.getChannels() < 1 || f.getChannels() > 2)
                throw new IOException("Use WAV PCM a 44,1 kHz, mono ou estéreo.");
            AudioFormat pcm = new AudioFormat(FS, 16, f.getChannels(), true, false);
            try (AudioInputStream input = AudioSystem.getAudioInputStream(pcm, source)) {
                int limit = 4 * FS * 600;
                byte[] data = input.readNBytes(limit + 4);
                if (data.length > limit || data.length == 0)
                    throw new IOException("Arquivo vazio ou acima do limite de memória do player.");
                if (f.getChannels() == 2) return data;
                byte[] stereo = new byte[data.length * 2];
                for (int i = 0; i < data.length / 2; i++) {
                    stereo[i*4] = stereo[i*4+2] = data[i*2];
                    stereo[i*4+1] = stereo[i*4+3] = data[i*2+1];
                }
                return stereo;
            }
        }
    }

    static void wav(File file, byte[] bytes) throws IOException {
        try (var audio = new AudioInputStream(new ByteArrayInputStream(bytes), FORMAT, bytes.length / 4)) {
            AudioSystem.write(audio, AudioFileFormat.Type.WAVE, file);
        }
    }

    static final Color BG = new Color(12, 20, 30), PANEL = new Color(22, 34, 48);
    static final Color INK = new Color(235, 243, 250), SOFT = new Color(162, 184, 203);
    static final Color TEAL = new Color(81, 218, 188), AMBER = new Color(255, 196, 110);
    record View(double[] levels, int[] gains, String status, String note) {}
    static final class Dashboard extends JPanel {
        View view = new View(new double[]{-120,-120,-120,-120,-120,-120,-120,-120,-120,-120}, PRESETS[0], "Pronto", "");
        double[] curve = new double[480];
        int[] last;
        Dashboard() { setPreferredSize(new Dimension(1060, 500)); }
        protected void paintComponent(Graphics g) {
            Graphics2D a = (Graphics2D)g.create();
            a.scale(getWidth()/1060.0, getHeight()/500.0);
            draw(a, view);
            a.dispose();
        }
        void label(Graphics2D g, String s, int x, int y, int size, Color c) {
            g.setFont(new Font("SansSerif", Font.PLAIN, size)); g.setColor(c); g.drawString(s,x,y);
        }
        void draw(Graphics2D g, View v) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(BG); g.fillRect(0,0,1060,500);
            label(g,"Equalizador FIR",28,45,32,INK);
            label(g,"44,1 kHz  /  Estéreo  /  1.025 coeficientes",30,71,14,SOFT);
            label(g,v.status,702,49,15,TEAL);
            g.setColor(PANEL); g.fillRoundRect(24,94,1012,188,20,20);
            g.fillRoundRect(24,295,1012,188,20,20);
            label(g,"Espectro da saída",44,121,18,INK);
            label(g,"dBFS RMS   ·   FFT de 4.096 amostras",700,121,14,SOFT);
            for (int d : new int[]{0,-25,-50,-75}) {
                int y = 136 - d * 106 / 75;
                g.setColor(BG); g.drawLine(87,y,1016,y);
                label(g,Integer.toString(d),48,y+4,12,SOFT);
            }
            for (int b = 0; b < 10; b++) {
                int x = 96 + b*92;
                int height = (int)(106 * Math.clamp((v.levels[b]+75)/75,0,1));
                g.setPaint(new GradientPaint(x,136,TEAL,x,242,new Color(24,115,118)));
                g.fillRoundRect(x,242-height,72,height,6,6);
                label(g,BANDS[b],x+24,263,13,SOFT);
            }
            label(g,"Resposta do FIR combinado",44,323,18,INK);
            label(g,"Ganho (dB)   /   Hz",865,323,14,SOFT);
            if (!Arrays.equals(v.gains,last)) {
                double[] h = kernel(v.gains);
                for (int i = 0; i < curve.length; i++)
                    curve[i] = response(h,20 * Math.pow(1000,i/(curve.length-1.0)));
                last = v.gains.clone();
            }
            for (int d : new int[]{12,0,-12}) {
                int y = 395 - d*4;
                g.setColor(d == 0 ? SOFT : BG); g.drawLine(88,y,1000,y);
                label(g,Integer.toString(d),51,y+4,12,SOFT);
            }
            for (int f : new int[]{20,100,330,1000,3300,10000,20000}) {
                int x = (int)(88+912*Math.log(f/20.0)/Math.log(1000));
                label(g,f < 1000 ? ""+f : String.format(java.util.Locale.ROOT,f%1000==0 ? "%.0f" : "%.1f",f/1000.0)+"k",x-7,466,12,SOFT);
            }
            Path2D p = new Path2D.Double();
            p.moveTo(88,395-4*curve[0]);
            for (int i = 1; i < curve.length; i++)
                p.lineTo(88+912*i/(curve.length-1.0),395-4*curve[i]);
            g.setColor(AMBER); g.setStroke(new BasicStroke(2.5f)); g.draw(p);
        }
    }

    static void gui() {
        JFrame frame = new JFrame("Equalizador FIR de cinco bandas");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        Dashboard panel = new Dashboard();
        JPanel toolbar = new JPanel(), controls = new JPanel(new GridLayout(1,5,12,4));
        toolbar.setBackground(PANEL); controls.setBackground(BG);
        JButton open = new JButton("Abrir WAV"), play = new JButton("Reproduzir"), stop = new JButton("Parar");
        JLabel fileLabel = new JLabel("Selecione um arquivo"); fileLabel.setForeground(INK);
        toolbar.add(open); toolbar.add(play); toolbar.add(stop);
        AtomicReference<int[]> gains = new AtomicReference<>(PRESETS[0]);
        AtomicReference<View> snapshot = new AtomicReference<>();
        JSlider[] sliders = new JSlider[5];
        JLabel[] readings = new JLabel[5];
        final boolean[] settingPreset = {false};
        for (int b = 0; b < 5; b++) {
            JPanel card = new JPanel(new BorderLayout()); card.setBackground(PANEL);
            JLabel center = new JLabel(CENTERS[b], SwingConstants.CENTER); center.setForeground(INK);
            readings[b] = new JLabel("0 dB",SwingConstants.CENTER); readings[b].setForeground(TEAL);
            JSlider slider = new JSlider(SwingConstants.VERTICAL,-12,12,0);
            slider.setMajorTickSpacing(6); slider.setPaintTicks(true);
            slider.setOpaque(false); sliders[b] = slider;
            slider.addChangeListener(e -> {
                if (settingPreset[0]) return;
                int[] value = new int[5];
                for (int i = 0; i < 5; i++) {
                    value[i] = sliders[i].getValue();
                    readings[i].setText(String.format("%+d dB",value[i]));
                }
                gains.set(value);
            });
            card.add(center,BorderLayout.NORTH); card.add(slider); card.add(readings[b],BorderLayout.SOUTH); controls.add(card);
        }
        for (int i = 0; i < MODES.length; i++) {
            int j = i; JButton preset = new JButton(MODES[i]); toolbar.add(preset);
            preset.addActionListener(e -> {
                settingPreset[0] = true;
                for(int b=0;b<5;b++) {
                    sliders[b].setValue(PRESETS[j][b]);
                    readings[b].setText(String.format("%+d dB",PRESETS[j][b]));
                }
                gains.set(PRESETS[j]);
                settingPreset[0] = false;
            });
        }
        toolbar.add(fileLabel);
        class Player {
            File file = new File("eletronica.wav");
            volatile boolean stopRequested;
            Thread thread;
            void play() {
                if (thread != null && thread.isAlive()) return;
                if (!file.isFile()) { JOptionPane.showMessageDialog(frame,"Abra um arquivo WAV primeiro."); return; }
                File selected = file;
                stopRequested = false;
                thread = new Thread(() -> {
                    try {
                        byte[] input = load(selected);
                        byte[] chunk = new byte[BLOCK*4], output = new byte[BLOCK*4];
                        Engine engine = new Engine();
                        try (SourceDataLine line = AudioSystem.getSourceDataLine(FORMAT)) {
                            line.open(FORMAT, BLOCK*4*8); line.start();
                            for (int offset=0; offset<input.length && !stopRequested; offset+=chunk.length) {
                                int bytes = Math.min(chunk.length,input.length-offset);
                                System.arraycopy(input,offset,chunk,0,bytes);
                                engine.process(chunk,output,bytes/4,gains.get());
                                line.write(output,0,bytes);
                                if (engine.samples % 2048 == 0)
                                    snapshot.set(new View(engine.spectrum(),engine.gains,
                                        String.format("%.1f s   /   clipping %d",engine.samples/(double)FS,engine.clips),""));
                            }
                            if (stopRequested) line.flush(); else line.drain();
                        }
                    } catch (Exception ex) {
                        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(frame,ex.toString(),"Áudio",JOptionPane.ERROR_MESSAGE));
                    } finally { snapshot.set(null); }
                },"Audio FIR");
                thread.start();
            }
        }
        Player player = new Player();
        if (player.file.isFile()) fileLabel.setText(player.file.getName());
        open.addActionListener(e -> {
            JFileChooser picker = new JFileChooser(new File("."));
            picker.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("Áudio WAV","wav"));
            if (picker.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
                player.stopRequested = true;
                player.file = picker.getSelectedFile(); fileLabel.setText(player.file.getName());
            }
        });
        play.addActionListener(e -> player.play());
        stop.addActionListener(e -> player.stopRequested = true);
        double[] silence = new double[10]; Arrays.fill(silence,-120);
        new Timer(46,e -> {
            View v = snapshot.get();
            panel.view = new View(v == null ? silence : v.levels,gains.get(),v == null ? "Pronto" : v.status,"");
            panel.repaint();
        }).start();
        frame.add(toolbar,BorderLayout.NORTH); frame.add(panel); frame.add(controls,BorderLayout.SOUTH);
        frame.pack(); frame.setMinimumSize(new Dimension(850,620)); frame.setLocationRelativeTo(null); frame.setVisible(true);
    }

    static void verify() {
        double[] h = kernel(PRESETS[0]);
        double error = 0;
        for (int i=0;i<M;i++) error = Math.max(error,Math.abs(h[i]-(i==K?1:0)));
        Engine engine = new Engine();
        byte[] in = new byte[4096*4], out = new byte[in.length];
        var random = new java.util.Random(2026);
        random.nextBytes(in);
        engine.process(in,out,4096,PRESETS[0]);
        for (int i=0;i<out.length;i++) {
            byte expected = i < 4*K ? 0 : in[i-4*K];
            if (out[i] != expected) throw new AssertionError("PCM difere no byte " + i);
        }
        System.out.printf(java.util.Locale.ROOT,"Erro máximo plano: %.3e | PCM estéreo idêntico após %d amostras | clipping: %d%n",error,K,engine.clips);
        double[] centers = {100,330,1000,3300,10000};
        for (int[] preset : PRESETS) {
            double[] combined = kernel(preset);
            for (double f : centers) System.out.printf(java.util.Locale.ROOT,"%7.2f",response(combined,f));
            System.out.println();
        }
        Engine tone = new Engine();
        for (int i=0;i<4096;i++) {
            int value = (int)Math.round(16384*Math.sin(2*Math.PI*23*i/4096));
            for (int c=0;c<2;c++) { in[4*i+2*c]=(byte)value; in[4*i+2*c+1]=(byte)(value>>8); }
        }
        tone.process(in,out,4096,PRESETS[0]);
        tone.process(in,out,4096,PRESETS[0]);
        double measured=tone.spectrum()[3];
        if (Math.abs(measured+9.0309)>.03) throw new AssertionError("FFT " + measured);
        System.out.printf(java.util.Locale.ROOT,"FFT: seno de 247,63 Hz a 0,5 de pico: %.3f dBFS RMS na banda de 250 Hz%n",measured);
    }

    static void demo(Path directory) throws Exception {
        Files.createDirectories(directory);
        byte[] input = load(new File("eletronica.wav")), output = new byte[input.length];
        Dashboard panel = new Dashboard();
        Engine engine = new Engine();
        final int fps=20, frameSamples=FS/fps;
        BufferedImage img = new BufferedImage(1060,640,BufferedImage.TYPE_3BYTE_BGR);
        byte[] raw = ((java.awt.image.DataBufferByte)img.getRaster().getDataBuffer()).getData();
        try (var video = new BufferedOutputStream(Files.newOutputStream(directory.resolve("quadros.bgr")))) {
            for(int frame=0; (frame+1)*frameSamples*4<=input.length; frame++) {
                int mode=frame/(8*fps), preset=mode%4;
                int[] gains=PRESETS[preset];
                int start=frame*frameSamples, end=start+frameSamples;
                int remaining=0;
                for(int offset=start;offset<end;offset+=remaining) {
                    remaining=Math.min(BLOCK,end-offset);
                    byte[] chunk=Arrays.copyOfRange(input,4*offset,4*(offset+remaining));
                    byte[] processed=new byte[chunk.length];
                    engine.process(chunk,processed,remaining,gains);
                    System.arraycopy(processed,0,output,4*offset,processed.length);
                }
                Graphics2D g=img.createGraphics();
                panel.draw(g,new View(engine.spectrum(),gains,String.format("Demonstração   %02d s",frame/fps),""));
                g.setColor(BG); g.fillRect(0,500,1060,140);
                String[] captions={"Plano · comparação inicial", "Reforço de bumbo e baixo", "Atenuação das duas primeiras bandas", "Reforço do chimbal e dos transientes"};
                panel.label(g,captions[preset],30,619,18,INK);
                for(int b=0;b<5;b++) {
                    int x=30+b*202;
                    g.setColor(PANEL); g.fillRoundRect(x,503,190,82,12,12);
                    panel.label(g,CENTERS[b],x+15,530,15,SOFT);
                    g.setColor(SOFT); g.drawLine(x+18,559,x+172,559);
                    g.drawLine(x+95,553,x+95,565);
                    g.setColor(TEAL); g.fillOval(x+90+gains[b]*6,554,10,10);
                    panel.label(g,String.format("%+d dB",gains[b]),x+121,530,15,TEAL);
                }
                g.dispose();
                video.write(raw);
                if(frame%(8*fps)==3*fps && mode<4) ImageIO.write(img,"PNG",directory.resolve("modo"+preset+".png").toFile());
            }
        }
        wav(directory.resolve("saida.wav").toFile(),output);
        System.out.println("Amostras saturadas (por canal): " + engine.clips);
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--teste")) verify();
        else if (args.length > 1 && args[0].equals("--demo")) demo(Path.of(args[1]));
        else SwingUtilities.invokeLater(Equalizador::gui);
    }
}
