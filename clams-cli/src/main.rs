//! Command-line entry point for managing Clams content.
//!
//! Disclaimer: Written by an LLM. This file defines the CLI parser, interactive menu,
//! configuration-update flow, and dispatch for blog, project, and media operations.

mod blog;
mod client;
mod config;
mod file_io;
mod media_format;
mod projects;

use clap::{Parser, Subcommand};
use dialoguer::{Confirm, Input, Select};

#[derive(Parser)]
#[command(
    name = "clams-cli",
    about = "Manage Clams blog posts, projects, and media"
)]
struct Cli {
    #[arg(value_name = "BLOG_DIR")]
    blog_dir: Option<String>,
    #[command(subcommand)]
    command: Option<Command>,
}

#[derive(Subcommand)]
enum Command {
    Blog {
        #[command(subcommand)]
        action: BlogAction,
    },
    Project {
        #[command(subcommand)]
        action: ProjectAction,
    },
    #[command(alias = "images")]
    Media {
        #[command(subcommand)]
        action: Option<MediaAction>,
    },
    Config,
}

#[derive(Subcommand)]
enum BlogAction {
    Upload { dir: String },
    Edit { id: i64, dir: String },
    Delete { id: i64 },
}

#[derive(Subcommand)]
enum ProjectAction {
    Add,
    Edit { id: i64 },
    Remove { id: i64 },
}

#[derive(Subcommand)]
enum MediaAction {
    Upload { path: String },
    UploadDir { directory: String },
    Delete { uuid: String },
}

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let cli = Cli::parse();
    let mut config = config::Config::load()?;

    if matches!(&cli.command, Some(Command::Config)) {
        update_configuration(&mut config)?;
        return Ok(());
    }

    let client = client::ApiClient::new(&config)?;

    match (cli.blog_dir, cli.command) {
        (Some(dir), None) => blog::upload(&client, &dir, None)?,
        (_, Some(Command::Blog { action })) => match action {
            BlogAction::Upload { dir } => blog::upload(&client, &dir, None)?,
            BlogAction::Edit { id, dir } => blog::upload(&client, &dir, Some(id))?,
            BlogAction::Delete { id } => blog::delete(&client, id)?,
        },
        (_, Some(Command::Project { action })) => match action {
            ProjectAction::Add => projects::add(&client)?,
            ProjectAction::Edit { id } => projects::edit(&client, id)?,
            ProjectAction::Remove { id } => projects::remove(&client, id)?,
        },
        (_, Some(Command::Media { action })) => match action {
            Some(MediaAction::Upload { path }) => upload_media(&client, &path)?,
            Some(MediaAction::UploadDir { directory }) => {
                upload_media_directory(&client, &directory)?
            }
            Some(MediaAction::Delete { uuid }) => delete_media(&client, &uuid)?,
            None => print_media(&client)?,
        },
        (_, Some(Command::Config)) => unreachable!("configuration is handled before API setup"),
        (None, None) => interactive_menu(&client, &mut config)?,
    }
    Ok(())
}

fn update_configuration(config: &mut config::Config) -> Result<(), Box<dyn std::error::Error>> {
    loop {
        let updated = config.update_interactively()?;
        updated.save(&config::Config::get_config_path()?)?;
        *config = updated;
        match client::ApiClient::new(config)?.test_connection() {
            Ok(()) => {
                println!("Configuration saved and connection verified.");
                break;
            }
            Err(error) => {
                eprintln!("Configuration saved, but the connection test failed: {error}");
                if !Confirm::new()
                    .with_prompt("Try entering the configuration again?")
                    .default(false)
                    .interact()?
                {
                    break;
                }
            }
        }
    }
    Ok(())
}

fn print_media(client: &client::ApiClient) -> Result<(), Box<dyn std::error::Error>> {
    for media in client.list_media()? {
        println!(
            "{}\t{}\t{}\t{}\t/media/{}",
            media.uuid,
            media.original_filename.as_deref().unwrap_or("(unnamed)"),
            media.content_type.as_deref().unwrap_or("(unknown type)"),
            media.time_uploaded.as_deref().unwrap_or("(unknown time)"),
            media.uuid
        );
    }
    Ok(())
}

fn interactive_menu(
    client: &client::ApiClient,
    config: &mut config::Config,
) -> Result<(), Box<dyn std::error::Error>> {
    loop {
        match Select::new()
            .with_prompt("What would you like to manage?")
            .items(&["Blog posts", "Projects", "Media", "Configuration", "Exit"])
            .default(0)
            .interact()?
        {
            0 => blog_menu(client)?,
            1 => project_menu(client)?,
            2 => media_menu(client)?,
            3 => update_configuration(config)?,
            _ => break,
        }
    }
    Ok(())
}

fn blog_menu(client: &client::ApiClient) -> Result<(), Box<dyn std::error::Error>> {
    match Select::new()
        .with_prompt("Blog posts")
        .items(&["Upload post", "Edit post", "Delete post", "Back"])
        .default(0)
        .interact()?
    {
        0 => {
            let dir = Input::<String>::new()
                .with_prompt("Blog directory")
                .interact_text()?;
            blog::upload(client, &dir, None)?;
        }
        1 => {
            let id = Input::<i64>::new()
                .with_prompt("Post ID")
                .interact_text()?;
            let dir = Input::<String>::new()
                .with_prompt("Blog directory")
                .interact_text()?;
            blog::upload(client, &dir, Some(id))?;
        }
        2 => {
            let id = Input::<i64>::new()
                .with_prompt("Post ID")
                .interact_text()?;
            blog::delete(client, id)?;
        }
        _ => {}
    }
    Ok(())
}

fn project_menu(client: &client::ApiClient) -> Result<(), Box<dyn std::error::Error>> {
    match Select::new()
        .with_prompt("Projects")
        .items(&["Add project", "Edit project", "Remove project", "Back"])
        .default(0)
        .interact()?
    {
        0 => projects::add(client)?,
        1 => projects::edit_selected(client)?,
        2 => projects::remove_selected(client)?,
        _ => {}
    }
    Ok(())
}

fn media_menu(client: &client::ApiClient) -> Result<(), Box<dyn std::error::Error>> {
    match Select::new()
        .with_prompt("Media")
        .items(&[
            "Upload media file",
            "Upload media directory",
            "List media",
            "Delete media",
            "Back",
        ])
        .default(0)
        .interact()?
    {
        0 => {
            let path = Input::<String>::new()
                .with_prompt("Media file path")
                .interact_text()?;
            upload_media(client, &path)?;
        }
        1 => {
            let directory = Input::<String>::new()
                .with_prompt("Media directory")
                .interact_text()?;
            upload_media_directory(client, &directory)?;
        }
        2 => print_media(client)?,
        3 => {
            let uuid = Input::<String>::new()
                .with_prompt("Media UUID")
                .interact_text()?;
            delete_media(client, &uuid)?;
        }
        _ => {}
    }
    Ok(())
}

fn upload_media(client: &client::ApiClient, path: &str) -> Result<(), Box<dyn std::error::Error>> {
    let path = std::path::Path::new(path);
    file_io::validate_media(path)?;
    let upload = client.upload_media(path)?;
    println!("Media uploaded successfully.");
    println!("Filename: {}", upload.original_filename);
    println!("UUID: {}", upload.uuid);
    println!(
        "Content type: {}",
        upload.content_type.as_deref().unwrap_or("(unknown)")
    );
    println!("Uploaded at: {}", upload.time_uploaded);
    println!("URL: {}", upload.url);
    if let Some(warning) = upload.warning.as_deref() {
        println!("Warning: {warning}");
    }
    Ok(())
}

fn upload_media_directory(
    client: &client::ApiClient,
    directory: &str,
) -> Result<(), Box<dyn std::error::Error>> {
    let media_files = file_io::collect_media(directory)?;
    println!("Validated {} media file(s). Uploading...", media_files.len());

    let mut uploaded = 0;
    for media_file in media_files {
        upload_media(client, &media_file.to_string_lossy())?;
        uploaded += 1;
    }
    println!("Uploaded {uploaded} media file(s).");
    Ok(())
}

fn delete_media(
    client: &client::ApiClient,
    uuid: &str,
) -> Result<(), Box<dyn std::error::Error>> {
    if !Confirm::new()
        .with_prompt(format!(
            "Permanently delete media {uuid}? This cannot be undone and referenced media are protected."
        ))
        .default(false)
        .interact()?
    {
        return Ok(());
    }

    client.delete_media(uuid)?;
    println!("Media deleted.");
    Ok(())
}
