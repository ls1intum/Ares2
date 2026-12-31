#!/bin/bash
# Hands the generated SpecificExercise.cfg to Phobos. Run it in the exercise's folder.
# Phobos accepts complete paths only, so a relative path of the policy starts at that folder here.
set -e  # Exit immediately if a command exits with a non-zero status
set -u  # Treat unset variables as an error
TARGET_DIR="/var/tmp/opt/core"

# Prints why the configuration cannot be handed over and ends the script.
refuse() {
	printf 'PhobosCopyTool.sh: %s\n' "$1" >&2
	exit 1
}

# Prints the real folder the script runs in. The x keeps a line break at the end of its name.
project_folder() {
	pwd -P
	printf 'x'
}

# Whether the lines below a section header are paths.
holds_paths() {
	case "$1" in
	'[read]' | '[execute]' | '[write]' | '[create]' | '[create-symlink]' | '[delete]' | '[restructure]') return 0 ;;
	*) return 1 ;;
	esac
}

# Refuses a path that Phobos would read as another one, or that leads upwards.
require_readable_path() {
	case "$1" in
	*[*?#[]* | *[[:space:]] | *$'\n'* | *$'\r'*)
		refuse "Phobos cannot read the path '$1'. Rename the folder, or run the exercise in another one." ;;
	*/../* | */..)
		refuse "The path '$1' leads upwards with '..'. Write the path without it." ;;
	esac
}

# Refuses a path of the policy whose nearest existing folder or file lies outside the project.
require_inside_project() {
	local existing="$1"
	local real
	while [ ! -e "$existing" ] && [ ! -L "$existing" ]; do
		existing="${existing%/*}"
	done
	real="$(readlink -f -- "$existing")" || real=""
	if [ ! -e "$existing" ]; then
		real=""
	fi
	case "$real/" in
	"${PROJECT_DIR%/}"/*) return 0 ;;
	*) refuse "The path '$1' leads out of the project through a link." ;;
	esac
}

# Prints a path of the policy as a complete one. A complete path stays as it is.
complete_path() {
	local path="$1"
	local completed
	case "$path" in
	/*)
		printf '%s\n' "$path"
		return 0
		;;
	esac
	while [ "${path#./}" != "$path" ]; do
		path="${path#./}"
	done
	completed="${PROJECT_DIR%/}/$path"
	if [ "$path" = "." ] || [ -z "$path" ]; then
		completed="$PROJECT_DIR"
	fi
	require_readable_path "$completed"
	require_inside_project "$completed"
	printf '%s\n' "$completed"
}

# Whether a section of the base configuration grants what a section of the policy asks for.
# [restructure] holds the rights to create and to delete as well.
grants() {
	case "$1 $2" in
	"$2 $2" | '[restructure] [create]' | '[restructure] [delete]') return 0 ;;
	*) return 1 ;;
	esac
}

# Whether the base configuration of Phobos grants the right of a section on a path or above it.
granted_by_base() {
	local base
	local line
	local section
	for base in "$TARGET_DIR"/Base*.cfg; do
		[ -f "$base" ] || continue
		section=""
		while IFS= read -r line || [ -n "$line" ]; do
			line="${line%%#*}"
			line="${line#"${line%%[![:space:]]*}"}"
			line="${line%"${line##*[![:space:]]}"}"
			case "$line" in
			'') continue ;;
			'['*']') section="$line" ;;
			*)
				if grants "$section" "$1"; then
					case "$2/" in
					"${line%/}"/*) return 0 ;;
					esac
				fi
				;;
			esac
		done <"$base"
	done
	return 1
}

# Prints the entry of a section, unless the base grants it. Phobos refuses such an entry.
path_entry() {
	local completed
	completed="$(complete_path "$2")" || exit 1
	if granted_by_base "$1" "$completed"; then
		printf 'Left out of %s, since the base configuration of Phobos grants it: %s\n' "$1" "$completed" >&2
		return 0
	fi
	printf '%s\n' "$completed"
}

# Prints the configuration with complete paths.
complete_configuration() {
	local section=""
	local line
	while IFS= read -r line || [ -n "$line" ]; do
		case "$line" in
		'['*']')
			section="$line"
			printf '%s\n' "$line"
			;;
		'')
			printf '\n'
			;;
		*)
			if holds_paths "$section"; then
				path_entry "$section" "$line"
			else
				printf '%s\n' "$line"
			fi
			;;
		esac
	done <SpecificExercise.cfg
}

PROJECT_DIR="$(project_folder)"
PROJECT_DIR="${PROJECT_DIR%$'\n'x}"
CONFIGURATION="$(complete_configuration)"
printf '%s\n' "$CONFIGURATION" >"$TARGET_DIR/SpecificExercise.cfg"
