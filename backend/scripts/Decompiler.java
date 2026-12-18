/* ###
 * IP: GHIDRA
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
// Export decompiled C/H via CppExporter and write a JSON function index.

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import ghidra.app.script.GhidraScript;
import ghidra.app.util.Option;
import ghidra.app.util.exporter.CppExporter;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.FunctionIterator;

public class Decompiler extends GhidraScript {

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    @Override
    public void run() throws Exception {
        String[] args = getScriptArgs();
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: Decompiler.java <out_c_path> [functions_json_path]");
        }

        File outputFile = new File(args[0]);
        CppExporter cppExporter = new CppExporter();
        List<Option> options = new ArrayList<>();
        options.add(new Option(CppExporter.CREATE_HEADER_FILE, true));
        cppExporter.setOptions(options);
        cppExporter.setExporterServiceProvider(state.getTool());
        cppExporter.export(outputFile, currentProgram, null, monitor);

        if (args.length >= 2) {
            File jsonFile = new File(args[1]);
            try (BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(new FileOutputStream(jsonFile), StandardCharsets.UTF_8))) {
                writer.write("[\n");
                FunctionIterator iter = currentProgram.getFunctionManager().getFunctions(true);
                boolean first = true;
                while (iter.hasNext() && !monitor.isCancelled()) {
                    Function fn = iter.next();
                    if (!first) {
                        writer.write(",\n");
                    }
                    first = false;
                    long size = fn.getBody() != null ? fn.getBody().getNumAddresses() : 0L;
                    String addr = "0x" + fn.getEntryPoint().toString();
                    String sig = fn.getPrototypeString(false, false);
                    writer.write("  {\"name\": \"" + escapeJson(fn.getName())
                            + "\", \"address\": \"" + escapeJson(addr)
                            + "\", \"size\": " + size
                            + ", \"is_external\": " + fn.isExternal()
                            + ", \"is_thunk\": " + fn.isThunk()
                            + ", \"signature\": \"" + escapeJson(sig) + "\"}");
                }
                writer.write("\n]\n");
            }
        }
    }
}
