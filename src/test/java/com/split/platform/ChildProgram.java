package com.split.platform;

import java.io.PrintStream;
import java.util.Arrays;

/** A tiny program the tests run as an external process (Java runs the same on Windows and Linux, unlike sleep or cat). */
public final class ChildProgram {

    private ChildProgram() {
    }

    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "sleep" -> Thread.sleep(60_000);
            case "parent" -> {
                // starts a grandchild that sleeps, prints its pid, then sleeps itself
                Process child = new ProcessBuilder(javaBin(), "-cp", System.getProperty("java.class.path"),
                        ChildProgram.class.getName(), "sleep").inheritIO().start();
                System.out.println(child.pid());
                System.out.flush();
                Thread.sleep(60_000);
            }
            case "stderr-flood" -> {
                PrintStream err = System.err;
                byte[] chunk = new byte[1024];
                Arrays.fill(chunk, (byte) 'e');
                for (int i = 0; i < 5 * 1024; i++) {   // 5 MB
                    err.write(chunk, 0, chunk.length);
                }
                err.print("THE-END");
                err.flush();
            }
            case "stdout-flood" -> {
                byte[] chunk = new byte[1024];
                Arrays.fill(chunk, (byte) 'o');
                for (int i = 0; i < 3 * 1024; i++) {   // 3 MB
                    System.out.write(chunk, 0, chunk.length);
                }
                System.out.flush();
            }
            case "env" -> System.out.print(System.getenv(args[1]) == null ? "absent" : "present");
            case "echo" -> System.out.print(String.join("|", Arrays.copyOfRange(args, 1, args.length)));
            case "exit" -> System.exit(Integer.parseInt(args[1]));
            case "stdin" -> System.out.print(System.in.read());   // -1 when stdin is closed
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    static String javaBin() {
        return java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }
}
