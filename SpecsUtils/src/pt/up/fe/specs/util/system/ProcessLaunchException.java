/**
 * Copyright 2026 SPeCS.
 * 
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 * 
 * http://www.apache.org/licenses/LICENSE-2.0
 * 
 * Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on
 * an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package pt.up.fe.specs.util.system;

import java.io.IOException;

/**
 * Thrown when a process could not be started, for example because the program does not exist or is not executable.
 *
 * <p>
 * Failures after the process has started do not use this exception.
 */
public class ProcessLaunchException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ProcessLaunchException(IOException cause) {
        // ProcessBuilder already names the program and the working directory in its message
        super("Could not start process: " + cause.getMessage(), cause);
    }
}
