package com.remote.server;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * 文件管理：目录列表。
 * 实际的上传/下载在 FileServer 中完成，这里仅提供列表能力。
 */
public class FileManager {

    public static class Entry {
        public final String name;
        public final boolean dir;
        public final long size;

        public Entry(String name, boolean dir, long size) {
            this.name = name;
            this.dir = dir;
            this.size = size;
        }
    }

    public List<Entry> list(String path) {
        List<Entry> result = new ArrayList<>();
        if (path == null || path.isEmpty()) path = "/sdcard";
        File dir = new File(path);
        if (!dir.exists() || !dir.isDirectory()) {
            return result;
        }
        File[] fs = dir.listFiles();
        if (fs == null) return result;
        Arrays.sort(fs, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                if (a.isDirectory() != b.isDirectory()) {
                    return a.isDirectory() ? -1 : 1;
                }
                return a.getName().compareToIgnoreCase(b.getName());
            }
        });
        for (File f : fs) {
            result.add(new Entry(f.getName(), f.isDirectory(),
                    f.isDirectory() ? 0 : f.length()));
        }
        return result;
    }
}
