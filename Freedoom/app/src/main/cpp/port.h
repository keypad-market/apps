#pragma once
#include <jni.h>

extern JavaVM *port_vm;
extern jclass port_music;

/** Cuts off any playing sound effects. */
void port_silence(void);
void port_sound_pause(int paused);
