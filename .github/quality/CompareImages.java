import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

// ImageIO доступен вместе с JDK сборки. Сравниваем пиксели, исключая кодирование и метаданные PNG.
class CompareImages {
    static BufferedImage read(Path file) throws IOException {
        var image = ImageIO.read(file.toFile());
        String size = file.getFileName().toString().split("-")[0];
        if (image == null || !size.equals(image.getWidth() + "x" + image.getHeight())) {
            throw new IOException("Повреждён снимок или изменился размер " + file);
        }
        return image;
    }

    static String changed(BufferedImage current, Path before) throws IOException {
        int w = current.getWidth(), h = current.getHeight();
        var pixels = current.getRGB(0, 0, w, h, null, 0, w);
        int different = 0;
        for (int p : pixels) if (p != pixels[0]) different++;
        if (different == 0) throw new IOException("Одноцветный экран " + before.getFileName());
        if (!Files.isRegularFile(before)) return "первый снимок";
        var old = read(before).getRGB(0, 0, w, h, null, 0, w);
        int count = 0;
        for (int i = 0; i < pixels.length; i++) if (pixels[i] != old[i]) count++;
        return count == 0 ? "без изменений" :
            String.format(Locale.ROOT, "%d (%.2f%%)", count, 100.0 * count / old.length);
    }

    public static void main(String[] args) throws IOException {
        System.out.println("\n## Экран «Сегодня»\n\n| Платформа | Сценарий | Изменилось пикселей |\n|---|---|---:|");
        for (String platform : List.of("android", "windows")) {
            var required = new HashSet<String>();
            var sizes = platform.equals("android") ? List.of("320x480", "360x800", "480x900")
                                                  : List.of("320x480", "1366x768", "1920x1080");
            for (String size : sizes) for (int scale : List.of(90, 100, 110)) for (String lang : List.of("RU", "EN"))
                required.add(size + "-" + scale + "-" + lang);
            try (var files = Files.list(Path.of(args[0], platform))) {
                for (Path file : files.filter(f -> f.toString().endsWith(".png")).sorted().toList()) {
                    String name = file.getFileName().toString();
                    String[] parts = name.split("-", 4);
                    if (parts.length != 4 || !required.remove(parts[0] + "-" + parts[1] + "-" + parts[2]))
                        throw new IOException("Повтор или лишний сценарий " + file);
                    String diff = changed(read(file), Path.of(args[1], platform, name));
                    System.out.printf("| %s | %s | %s |%n", platform, name, diff);
                }
            }
            if (!required.isEmpty()) throw new IOException("Нет снимков " + platform + " " + required);
        }
    }
}
